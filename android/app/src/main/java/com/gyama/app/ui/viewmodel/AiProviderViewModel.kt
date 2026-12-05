package com.gyama.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewModelScope
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.ai.EntitlementPlanType
import com.gyama.app.core.ai.EntitlementVerificationStatus
import com.gyama.app.core.ai.ModelAvailabilityStatus
import com.gyama.app.core.ai.ModelCapabilityTestResult
import com.gyama.app.core.ai.ModelErrorBucket
import com.gyama.app.core.ai.ModelErrorBucketClassifier
import com.gyama.app.core.ai.ModelIntelligenceState
import com.gyama.app.core.ai.ModelPolicyEvaluation
import com.gyama.app.core.ai.OnboardingProgressState
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiChatMessageEntity
import com.gyama.app.data.local.entity.AiEntitlementEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.OperationalKnowledgeEntity
import com.gyama.app.data.repository.AiProviderBundle
import com.gyama.app.data.repository.AiProviderRepository
import com.gyama.app.data.repository.CustomProviderInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ModelIntelligenceFilter {
    ALL,
    ACTIVE,
    CHECKING,
    RATE_LIMITED,
    UNAVAILABLE,
    PAID_OR_CREDITS
}

fun matchesIntelligenceFilter(
    eval: ModelPolicyEvaluation?,
    filter: ModelIntelligenceFilter
): Boolean = when (filter) {
    ModelIntelligenceFilter.ALL -> true
    ModelIntelligenceFilter.ACTIVE ->
        eval?.intelligenceState == ModelIntelligenceState.ACTIVE
    ModelIntelligenceFilter.CHECKING ->
        eval == null ||
            eval.intelligenceState == ModelIntelligenceState.CHECKING ||
            eval.intelligenceState == ModelIntelligenceState.UNKNOWN_COST ||
            eval.status == ModelAvailabilityStatus.UNKNOWN_CHECKING
    ModelIntelligenceFilter.RATE_LIMITED ->
        eval?.intelligenceState == ModelIntelligenceState.RATE_LIMITED ||
            eval?.status == ModelAvailabilityStatus.RATE_LIMITED
    ModelIntelligenceFilter.UNAVAILABLE ->
        eval?.intelligenceState == ModelIntelligenceState.BLOCKED ||
            eval?.intelligenceState == ModelIntelligenceState.TEMPORARILY_UNAVAILABLE ||
            eval?.intelligenceState == ModelIntelligenceState.INVALID_CREDENTIALS ||
            eval?.intelligenceState == ModelIntelligenceState.UNSUPPORTED_CAPABILITY
    ModelIntelligenceFilter.PAID_OR_CREDITS ->
        eval?.intelligenceState == ModelIntelligenceState.PAID_APPROVAL_REQUIRED ||
            eval?.status == ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED ||
            eval?.status == ModelAvailabilityStatus.READY_CREDITS ||
            eval?.status == ModelAvailabilityStatus.READY_SUBSCRIPTION ||
            eval?.isBillable == true
}

data class AiActionBanner(
    val isError: Boolean,
    val messageKey: String,
    val detail: String? = null
)

data class RejectedModelEntry(
    val bundle: AiProviderBundle,
    val model: AiModelEntity,
    val evaluation: ModelPolicyEvaluation,
    val bucket: ModelErrorBucket
)

data class AiProviderUiState(
    val providers: List<AiProviderBundle> = emptyList(),
    val chatMessages: List<AiChatMessageEntity> = emptyList(),
    val knowledgeEntries: List<OperationalKnowledgeEntity> = emptyList(),
    val selectedTaskType: AiTaskType = AiTaskType.GENERAL_CHAT,
    val preferredProviderId: String? = null,
    val preferredModelId: String? = null,
    val selectedIntelligenceFilter: ModelIntelligenceFilter = ModelIntelligenceFilter.ALL,
    val isSendingPrompt: Boolean = false,
    val busyProviderId: String? = null,
    val isOnboardingKey: Boolean = false,
    val onboardingProgress: OnboardingProgressState? = null,
    val isSecureStorageAvailable: Boolean = true,
    val actionBanner: AiActionBanner? = null
) {
    val readyProviders: List<AiProviderBundle>
        get() = providers.filter { it.isReadyForRequests }

    val connectedProviders: List<AiProviderBundle>
        get() = providers.filter { it.activeKeyCount > 0 || it.keys.isNotEmpty() }

    val unconfiguredProviders: List<AiProviderBundle>
        get() = providers.filter { it.activeKeyCount == 0 && it.keys.isEmpty() }

    val connectedProviderCount: Int
        get() = providers.count { it.effectiveHealthStatus == ProviderHealthStatus.CONNECTED }

    val totalRequestEstimate: Int
        get() = providers.sumOf { it.provider.requestCountEstimate }

    val totalTokensReported: Long
        get() = providers.sumOf { it.provider.totalTokensReported }

    val totalModelCount: Int
        get() = providers.sumOf { it.models.size }

    val activeInferenceCount: Int
        get() = providers.sumOf { it.activeInferenceModelCount }

    val totalWorkingModelsCount: Int
        get() = connectedProviders.sumOf { it.workingModels.size }

    val totalUncheckedFreeModelsCount: Int
        get() = connectedProviders.sumOf { it.uncheckedFreeModels.size }

    val totalRejectedModelsCount: Int
        get() = connectedProviders.sumOf { it.rejectedModels.size }

    val rejectedModelsByBucket: Map<ModelErrorBucket, List<RejectedModelEntry>>
        get() = connectedProviders.flatMap { bundle ->
            bundle.rejectedModels.mapNotNull { model ->
                val eval = bundle.modelEvaluations[model.modelId] ?: return@mapNotNull null
                RejectedModelEntry(
                    bundle = bundle,
                    model = model,
                    evaluation = eval,
                    bucket = ModelErrorBucketClassifier.classify(model, eval)
                )
            }
        }.groupBy { it.bucket }

    val checkingModelCount: Int
        get() = providers.sumOf { it.checkingModelCount }

    val rateLimitedModelCount: Int
        get() = providers.sumOf { it.rateLimitedModelCount }

    val unavailableModelCount: Int
        get() = providers.sumOf { it.blockedOrUnavailableModelCount }

    val paidOrCreditsModelCount: Int
        get() = providers.sumOf { bundle ->
            bundle.models.count { model ->
                matchesIntelligenceFilter(
                    bundle.modelEvaluations[model.modelId],
                    ModelIntelligenceFilter.PAID_OR_CREDITS
                )
            }
        }

    val quotaNotExposedCount: Int
        get() = providers.sumOf { bundle ->
            bundle.models.count { model ->
                bundle.modelEvaluations[model.modelId]?.quotaExposed == false
            }
        }

    val activeTargetBundle: AiProviderBundle?
        get() = if (preferredProviderId != null) {
            readyProviders.firstOrNull { it.provider.id == preferredProviderId }
        } else {
            readyProviders.firstOrNull { it.workingModels.isNotEmpty() } ?: readyProviders.firstOrNull()
        }
}

class AiProviderViewModel(
    private val repository: AiProviderRepository
) : ViewModel() {

    private val _selectedTaskType = MutableStateFlow(AiTaskType.GENERAL_CHAT)
    private val _preferredProviderId = MutableStateFlow<String?>(null)
    private val _preferredModelId = MutableStateFlow<String?>(null)
    private val _selectedIntelligenceFilter = MutableStateFlow(ModelIntelligenceFilter.ALL)
    private val _isSending = MutableStateFlow(false)
    private val _busyProviderId = MutableStateFlow<String?>(null)
    private val _isOnboardingKey = MutableStateFlow(false)
    private val _onboardingProgress = MutableStateFlow<OnboardingProgressState?>(null)
    private val _banner = MutableStateFlow<AiActionBanner?>(null)

    private val controlFlow = combine(
        _selectedTaskType,
        _preferredProviderId,
        _preferredModelId,
        _isSending,
        _busyProviderId
    ) { task, prefProv, prefModel, sending, busyProv ->
        AiControlTransient(task, prefProv, prefModel, sending, busyProv)
    }

    private val metaFlow = combine(
        _isOnboardingKey,
        _onboardingProgress,
        _banner,
        _selectedIntelligenceFilter
    ) { onboarding, progress, banner, filter ->
        AiMetaTransient(onboarding, progress, banner, filter)
    }

    val uiState: StateFlow<AiProviderUiState> = combine(
        repository.observeProviderBundles(),
        repository.observeChatMessages(),
        repository.observeOperationalKnowledge(),
        controlFlow,
        metaFlow
    ) { providers, chat, knowledge, ctrl, meta ->
        AiProviderUiState(
            providers = providers,
            chatMessages = chat,
            knowledgeEntries = knowledge,
            selectedTaskType = ctrl.taskType,
            preferredProviderId = ctrl.preferredProviderId,
            preferredModelId = ctrl.preferredModelId,
            selectedIntelligenceFilter = meta.filter,
            isSendingPrompt = ctrl.isSending,
            busyProviderId = ctrl.busyProviderId,
            isOnboardingKey = meta.isOnboardingKey,
            onboardingProgress = meta.onboardingProgress,
            isSecureStorageAvailable = repository.isSecureStorageAvailable(),
            actionBanner = meta.banner
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = AiProviderUiState(
            isSecureStorageAvailable = repository.isSecureStorageAvailable()
        )
    )

    init {
        safeLaunch(fallbackErrorKey = "ai_operation_failed") {
            repository.seedBuiltInCatalogIfNeeded()
        }
    }

    private fun safeLaunch(
        fallbackErrorKey: String = "ai_operation_failed",
        block: suspend () -> Unit
    ) {
        viewModelScope.launch {
            try {
                block()
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _banner.value = AiActionBanner(
                    isError = true,
                    messageKey = fallbackErrorKey,
                    detail = ApiKeyManager.redactSecrets(ex.message.orEmpty())
                )
            }
        }
    }

    fun dismissBanner() {
        _banner.value = null
    }

    fun selectTaskType(taskType: AiTaskType) {
        _selectedTaskType.value = taskType
    }

    fun selectPreferredProvider(providerId: String?, modelId: String? = null) {
        _preferredProviderId.value = providerId
        _preferredModelId.value = modelId
    }

    fun selectIntelligenceFilter(filter: ModelIntelligenceFilter) {
        _selectedIntelligenceFilter.value = filter
    }

    fun dismissOnboardingProgress() {
        _onboardingProgress.value = null
    }

    fun submitUniversalApiKey(
        rawSecret: String,
        nickname: String = "",
        explicitProviderId: String? = null,
        onDone: (String?) -> Unit = {}
    ) {
        if (_isOnboardingKey.value) return
        viewModelScope.launch {
            _isOnboardingKey.value = true
            _onboardingProgress.value = null
            try {
                val res = repository.submitUniversalApiKey(
                    rawSecret = rawSecret,
                    nickname = nickname,
                    explicitProviderId = explicitProviderId,
                    maxFreeProbeCount = AiProviderRepository.DEFAULT_ONBOARDING_BATCH_PROBE_LIMIT,
                    onProgress = { progress -> _onboardingProgress.value = progress }
                )
                res.fold(
                    onSuccess = { outcome ->
                        val ok = outcome.healthCheck.credentialsAccepted ||
                            outcome.healthCheck.status == ProviderHealthStatus.CONNECTED
                        _banner.value = AiActionBanner(
                            isError = !ok,
                            messageKey = if (ok) "ai_universal_onboard_success" else "ai_test_failed",
                            detail = "${outcome.providerName} · ${outcome.keyEntity.maskedHint} · PASS: ${outcome.passedModelsCount} · Rejected: ${outcome.failedModelsCount}"
                        )
                        onDone(outcome.providerId)
                    },
                    onFailure = { ex ->
                        _banner.value = AiActionBanner(
                            isError = true,
                            messageKey = ex.message ?: "err_api_key_invalid",
                            detail = ApiKeyManager.redactSecrets(ex.message.orEmpty(), rawSecret)
                        )
                        onDone(null)
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _banner.value = AiActionBanner(
                    isError = true,
                    messageKey = "ai_operation_failed",
                    detail = ApiKeyManager.redactSecrets(ex.message.orEmpty(), rawSecret)
                )
                onDone(null)
            } finally {
                _isOnboardingKey.value = false
            }
        }
    }

    fun verifyRemainingFreeModels(providerId: String) {
        if (_busyProviderId.value != null || _isOnboardingKey.value) return
        viewModelScope.launch {
            _busyProviderId.value = providerId
            try {
                val summary = repository.verifyFreeModelsBatch(
                    providerId = providerId,
                    maxCount = AiProviderRepository.DEFAULT_ONBOARDING_BATCH_PROBE_LIMIT,
                    includeAlreadyChecked = false,
                    onProgress = { progress -> _onboardingProgress.value = progress }
                )
                _onboardingProgress.value = OnboardingProgressState(
                    stage = com.gyama.app.core.ai.OnboardingStage.COMPLETED,
                    providerName = summary.providerName,
                    totalCandidates = summary.totalChecked,
                    checkedCount = summary.totalChecked,
                    passedCount = summary.passedCount,
                    failedCount = summary.failedCount,
                    statusNote = "PASS: ${summary.passedCount}, Rejected: ${summary.failedCount}, Unchecked: ${summary.remainingUncheckedFree}"
                )
                _banner.value = AiActionBanner(
                    isError = summary.passedCount == 0 && summary.failedCount > 0,
                    messageKey = if (summary.passedCount > 0) "ai_batch_verify_done" else "ai_inference_test_failed",
                    detail = "${summary.providerName}: ${summary.passedCount} PASS · ${summary.failedCount} rejected"
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _banner.value = AiActionBanner(
                    isError = true,
                    messageKey = "ai_inference_test_failed",
                    detail = ApiKeyManager.redactSecrets(ex.message.orEmpty())
                )
            } finally {
                _busyProviderId.value = null
            }
        }
    }

    fun inspectModelDetails(
        providerId: String,
        model: AiModelEntity,
        allowBillableExecution: Boolean = false,
        onResult: (ModelCapabilityTestResult) -> Unit = {}
    ) {
        if (_busyProviderId.value != null) return
        viewModelScope.launch {
            _busyProviderId.value = providerId
            try {
                val res = repository.inspectModelDetails(providerId, model, allowBillableExecution)
                val ok = res.basicTextSucceeded
                _banner.value = AiActionBanner(
                    isError = !ok,
                    messageKey = if (ok) "ai_model_details_refreshed" else "ai_inference_test_failed",
                    detail = res.healthResult.message
                )
                onResult(res)
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _banner.value = AiActionBanner(
                    isError = true,
                    messageKey = "ai_inference_test_failed",
                    detail = ApiKeyManager.redactSecrets(ex.message.orEmpty())
                )
            } finally {
                _busyProviderId.value = null
            }
        }
    }

    fun addCustomProvider(input: CustomProviderInput, onAdded: () -> Unit = {}) {
        safeLaunch(fallbackErrorKey = "err_provider_url_invalid") {
            val result = repository.addCustomProvider(input)
            result.fold(
                onSuccess = {
                    _banner.value = AiActionBanner(false, "ai_custom_provider_added", input.displayName.trim())
                    onAdded()
                },
                onFailure = { ex ->
                    _banner.value = AiActionBanner(true, ex.message ?: "err_provider_url_invalid")
                }
            )
        }
    }

    fun deleteCustomProvider(provider: AiProviderEntity) {
        safeLaunch {
            repository.deleteCustomProvider(provider)
            if (_preferredProviderId.value == provider.id) {
                _preferredProviderId.value = null
                _preferredModelId.value = null
            }
            _banner.value = AiActionBanner(false, "ai_provider_deleted", provider.displayName)
        }
    }

    fun toggleProviderEnabled(provider: AiProviderEntity, enabled: Boolean) {
        safeLaunch {
            repository.toggleProviderEnabled(provider, enabled)
        }
    }

    fun toggleProviderPaused(provider: AiProviderEntity, paused: Boolean) {
        safeLaunch {
            repository.toggleProviderPaused(provider, paused)
        }
    }

    fun setUnknownCostApproval(provider: AiProviderEntity, approved: Boolean) {
        safeLaunch {
            repository.setUnknownCostApproval(provider, approved)
        }
    }

    fun setProviderPaidPolicy(
        providerId: String,
        enabled: Boolean,
        maxSpendUsd: Double,
        period: String = "MONTHLY",
        perTaskLimitUsd: Double = 0.0
    ) {
        safeLaunch {
            repository.setProviderPaidPolicy(providerId, enabled, maxSpendUsd, period, perTaskLimitUsd)
            _banner.value = AiActionBanner(
                isError = false,
                messageKey = if (enabled) "ai_paid_policy_enabled" else "ai_paid_policy_disabled"
            )
        }
    }

    fun disableAllPaidUsageImmediately() {
        safeLaunch {
            repository.disableAllPaidUsageImmediately()
            _banner.value = AiActionBanner(false, "ai_paid_policy_disabled")
        }
    }

    fun setModelPaidApproval(model: AiModelEntity, approved: Boolean, maxSpendUsd: Double) {
        safeLaunch {
            repository.setModelPaidApproval(model, approved, maxSpendUsd)
        }
    }

    fun acceptModelByOwner(providerId: String, model: AiModelEntity) {
        safeLaunch {
            repository.acceptModelByOwner(providerId, model)
            _banner.value = AiActionBanner(
                isError = false,
                messageKey = "ai_model_owner_accepted_banner",
                detail = model.modelId
            )
        }
    }

    fun revokeOwnerModelAcceptance(model: AiModelEntity) {
        safeLaunch {
            repository.revokeOwnerModelAcceptance(model)
            _banner.value = AiActionBanner(
                isError = false,
                messageKey = "ai_model_owner_revoked_banner",
                detail = model.modelId
            )
        }
    }

    fun updateModelPricing(
        model: AiModelEntity,
        inputPricePerMillionUsd: Double?,
        outputPricePerMillionUsd: Double?,
        freeTierEligible: Boolean?
    ) {
        safeLaunch {
            repository.updateModelPricing(model, inputPricePerMillionUsd, outputPricePerMillionUsd, freeTierEligible)
            _banner.value = AiActionBanner(false, "ai_pricing_updated", model.modelId)
        }
    }

    fun addEntitlement(
        providerId: String,
        planType: EntitlementPlanType,
        planName: String,
        verificationStatus: EntitlementVerificationStatus,
        includedModelsCsv: String = "*",
        includedUsageSummary: String = "",
        restrictionsNote: String = "",
        resetPeriod: String = "MONTHLY",
        creditsRemainingUsd: Double? = null
    ) {
        safeLaunch {
            repository.addOrUpdateEntitlement(
                providerId = providerId,
                planType = planType,
                planName = planName,
                verificationStatus = verificationStatus,
                includedModelsCsv = includedModelsCsv,
                includedUsageSummary = includedUsageSummary,
                restrictionsNote = restrictionsNote,
                resetPeriod = resetPeriod,
                creditsRemainingUsd = creditsRemainingUsd
            )
            _banner.value = AiActionBanner(false, "ai_entitlement_saved", planName)
        }
    }

    fun deleteEntitlement(entitlement: AiEntitlementEntity) {
        safeLaunch {
            repository.deleteEntitlement(entitlement)
        }
    }

    fun moveProviderPriority(providerId: String, moveUp: Boolean) {
        safeLaunch {
            repository.moveProviderPriority(providerId, moveUp)
        }
    }

    fun addApiKey(providerId: String, nickname: String, rawSecret: String, onDone: () -> Unit = {}) {
        safeLaunch(fallbackErrorKey = "err_api_key_invalid") {
            val result = repository.addApiKey(providerId, nickname, rawSecret, autoVerify = true)
            result.fold(
                onSuccess = { entity ->
                    _banner.value = AiActionBanner(false, "ai_key_saved", "${entity.nickname} (${entity.maskedHint})")
                    onDone()
                },
                onFailure = { ex ->
                    _banner.value = AiActionBanner(true, ex.message ?: "err_api_key_invalid")
                }
            )
        }
    }

    fun replaceApiKey(key: AiApiKeyEntity, newRawSecret: String, onDone: () -> Unit = {}) {
        safeLaunch(fallbackErrorKey = "err_api_key_invalid") {
            val result = repository.replaceApiKey(key, newRawSecret)
            result.fold(
                onSuccess = { updated ->
                    _banner.value = AiActionBanner(false, "ai_key_replaced", "${updated.nickname} (${updated.maskedHint})")
                    onDone()
                },
                onFailure = { ex ->
                    _banner.value = AiActionBanner(true, ex.message ?: "err_api_key_invalid")
                }
            )
        }
    }

    fun toggleApiKeyEnabled(key: AiApiKeyEntity, enabled: Boolean) {
        safeLaunch {
            repository.toggleApiKeyEnabled(key, enabled)
        }
    }

    fun deleteApiKey(key: AiApiKeyEntity) {
        safeLaunch {
            repository.deleteApiKey(key)
            _banner.value = AiActionBanner(false, "ai_key_deleted", key.nickname)
        }
    }

    fun addManualModel(
        providerId: String,
        modelId: String,
        displayName: String = "",
        supportsJson: Boolean = true,
        onDone: () -> Unit = {}
    ) {
        safeLaunch(fallbackErrorKey = "err_model_id_required") {
            val result = repository.addManualModel(
                providerId = providerId,
                modelId = modelId,
                displayName = displayName,
                supportsJson = supportsJson
            )
            result.fold(
                onSuccess = { isFreeVerified ->
                    _banner.value = if (isFreeVerified) {
                        AiActionBanner(false, "ai_model_added", modelId.trim())
                    } else {
                        AiActionBanner(false, "ai_model_added_unverified", modelId.trim())
                    }
                    onDone()
                },
                onFailure = { ex ->
                    _banner.value = AiActionBanner(true, ex.message ?: "err_model_id_required")
                }
            )
        }
    }

    fun toggleModelEnabled(model: AiModelEntity, enabled: Boolean) {
        safeLaunch {
            repository.toggleModelEnabled(model, enabled)
        }
    }

    fun setDefaultModel(model: AiModelEntity) {
        safeLaunch {
            repository.setDefaultModel(model)
            _banner.value = AiActionBanner(false, "ai_default_model_updated", model.modelId)
        }
    }

    fun deleteModel(model: AiModelEntity) {
        safeLaunch {
            repository.deleteModel(model)
        }
    }

    fun testConnection(providerId: String, specificKeyId: String? = null) {
        if (_busyProviderId.value != null) return
        viewModelScope.launch {
            _busyProviderId.value = providerId
            try {
                val res = repository.testProviderConnection(providerId, specificKeyId)
                val ok = res.credentialsAccepted || res.status == ProviderHealthStatus.CONNECTED
                _banner.value = AiActionBanner(
                    isError = !ok,
                    messageKey = if (ok) "ai_test_success" else "ai_test_failed",
                    detail = res.message
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _banner.value = AiActionBanner(
                    isError = true,
                    messageKey = "ai_test_failed",
                    detail = ApiKeyManager.redactSecrets(ex.message.orEmpty())
                )
            } finally {
                _busyProviderId.value = null
            }
        }
    }

    fun testFreeInference(providerId: String) {
        if (_busyProviderId.value != null) return
        viewModelScope.launch {
            _busyProviderId.value = providerId
            try {
                val res = repository.testFreeInference(providerId)
                val ok = res.inferenceSucceeded
                _banner.value = AiActionBanner(
                    isError = !ok,
                    messageKey = if (ok) "ai_inference_test_success" else "ai_inference_test_failed",
                    detail = res.message
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _banner.value = AiActionBanner(
                    isError = true,
                    messageKey = "ai_inference_test_failed",
                    detail = ApiKeyManager.redactSecrets(ex.message.orEmpty())
                )
            } finally {
                _busyProviderId.value = null
            }
        }
    }

    fun testSingleModel(providerId: String, model: AiModelEntity, allowBillableExecution: Boolean = false) {
        if (_busyProviderId.value != null) return
        viewModelScope.launch {
            _busyProviderId.value = providerId
            try {
                val res = repository.testSingleModel(providerId, model, allowBillableExecution)
                val ok = res.basicTextSucceeded
                _banner.value = AiActionBanner(
                    isError = !ok,
                    messageKey = if (ok) "ai_inference_test_success" else "ai_inference_test_failed",
                    detail = res.healthResult.message
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _banner.value = AiActionBanner(
                    isError = true,
                    messageKey = "ai_inference_test_failed",
                    detail = ApiKeyManager.redactSecrets(ex.message.orEmpty())
                )
            } finally {
                _busyProviderId.value = null
            }
        }
    }

    fun discoverModels(providerId: String) {
        if (_busyProviderId.value != null) return
        viewModelScope.launch {
            _busyProviderId.value = providerId
            try {
                val res = repository.discoverModelsForProvider(providerId)
                res.fold(
                    onSuccess = { count ->
                        _banner.value = AiActionBanner(
                            isError = false,
                            messageKey = "ai_models_discovered",
                            detail = "+$count"
                        )
                    },
                    onFailure = { ex ->
                        _banner.value = AiActionBanner(
                            isError = true,
                            messageKey = "ai_discovery_failed",
                            detail = ApiKeyManager.redactSecrets(ex.message.orEmpty())
                        )
                    }
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _banner.value = AiActionBanner(
                    isError = true,
                    messageKey = "ai_discovery_failed",
                    detail = ApiKeyManager.redactSecrets(ex.message.orEmpty())
                )
            } finally {
                _busyProviderId.value = null
            }
        }
    }

    fun sendPrompt(prompt: String, allowBillableExecution: Boolean = false, onSuccess: () -> Unit = {}) {
        if (_isSending.value || prompt.isBlank()) return
        viewModelScope.launch {
            _isSending.value = true
            try {
                val outcome = repository.sendAiPrompt(
                    prompt = prompt,
                    taskType = _selectedTaskType.value,
                    preferredProviderId = _preferredProviderId.value,
                    preferredModelId = _preferredModelId.value,
                    allowBillableExecution = allowBillableExecution
                )
                when (outcome) {
                    is AiRoutingOutcome.Success -> {
                        onSuccess()
                    }
                    is AiRoutingOutcome.Failure -> {
                        _banner.value = AiActionBanner(
                            isError = true,
                            messageKey = outcome.errorKey,
                            detail = ApiKeyManager.redactSecrets(outcome.detailMessage)
                        )
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: Exception) {
                _banner.value = AiActionBanner(
                    isError = true,
                    messageKey = "ai_all_providers_failed",
                    detail = ApiKeyManager.redactSecrets(ex.message.orEmpty())
                )
            } finally {
                _isSending.value = false
            }
        }
    }

    fun clearChatHistory() {
        safeLaunch {
            repository.clearChatHistory()
        }
    }

    fun toggleKnowledgeVerified(entry: OperationalKnowledgeEntity) {
        safeLaunch {
            repository.toggleKnowledgeVerified(entry)
        }
    }

    fun deleteKnowledgeEntry(entry: OperationalKnowledgeEntity) {
        safeLaunch {
            repository.deleteKnowledgeEntry(entry)
        }
    }

    fun clearAllKnowledge() {
        safeLaunch {
            repository.clearAllKnowledge()
        }
    }

    private data class AiControlTransient(
        val taskType: AiTaskType,
        val preferredProviderId: String?,
        val preferredModelId: String?,
        val isSending: Boolean,
        val busyProviderId: String?
    )

    private data class AiMetaTransient(
        val isOnboardingKey: Boolean,
        val onboardingProgress: OnboardingProgressState?,
        val banner: AiActionBanner?,
        val filter: ModelIntelligenceFilter
    )

    companion object {
        fun Factory(
            repository: AiProviderRepository
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                AiProviderViewModel(repository)
            }
        }
    }
}
