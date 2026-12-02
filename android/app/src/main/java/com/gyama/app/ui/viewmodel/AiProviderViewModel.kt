package com.gyama.app.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiChatMessageEntity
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

data class AiActionBanner(
    val isError: Boolean,
    val messageKey: String,
    val detail: String? = null
)

data class AiProviderUiState(
    val providers: List<AiProviderBundle> = emptyList(),
    val chatMessages: List<AiChatMessageEntity> = emptyList(),
    val knowledgeEntries: List<OperationalKnowledgeEntity> = emptyList(),
    val selectedTaskType: AiTaskType = AiTaskType.GENERAL_CHAT,
    val preferredProviderId: String? = null,
    val preferredModelId: String? = null,
    val isSendingPrompt: Boolean = false,
    val busyProviderId: String? = null,
    val isSecureStorageAvailable: Boolean = true,
    val actionBanner: AiActionBanner? = null
) {
    val readyProviders: List<AiProviderBundle>
        get() = providers.filter { it.isReadyForRequests }

    val connectedProviderCount: Int
        get() = providers.count { it.provider.healthStatus == ProviderHealthStatus.CONNECTED }

    val totalRequestEstimate: Int
        get() = providers.sumOf { it.provider.requestCountEstimate }

    val totalTokensReported: Long
        get() = providers.sumOf { it.provider.totalTokensReported }

    val activeTargetBundle: AiProviderBundle?
        get() = if (preferredProviderId != null) {
            readyProviders.firstOrNull { it.provider.id == preferredProviderId }
        } else {
            readyProviders.firstOrNull()
        }
}

class AiProviderViewModel(
    private val repository: AiProviderRepository
) : ViewModel() {

    private val _selectedTaskType = MutableStateFlow(AiTaskType.GENERAL_CHAT)
    private val _preferredProviderId = MutableStateFlow<String?>(null)
    private val _preferredModelId = MutableStateFlow<String?>(null)
    private val _isSending = MutableStateFlow(false)
    private val _busyProviderId = MutableStateFlow<String?>(null)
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

    val uiState: StateFlow<AiProviderUiState> = combine(
        repository.observeProviderBundles(),
        repository.observeChatMessages(),
        repository.observeOperationalKnowledge(),
        controlFlow,
        _banner
    ) { providers, chat, knowledge, ctrl, banner ->
        AiProviderUiState(
            providers = providers,
            chatMessages = chat,
            knowledgeEntries = knowledge,
            selectedTaskType = ctrl.taskType,
            preferredProviderId = ctrl.preferredProviderId,
            preferredModelId = ctrl.preferredModelId,
            isSendingPrompt = ctrl.isSending,
            busyProviderId = ctrl.busyProviderId,
            isSecureStorageAvailable = repository.isSecureStorageAvailable(),
            actionBanner = banner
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

    fun moveProviderPriority(providerId: String, moveUp: Boolean) {
        safeLaunch {
            repository.moveProviderPriority(providerId, moveUp)
        }
    }

    fun addApiKey(providerId: String, nickname: String, rawSecret: String, onDone: () -> Unit = {}) {
        safeLaunch(fallbackErrorKey = "err_api_key_invalid") {
            val result = repository.addApiKey(providerId, nickname, rawSecret)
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
                        AiActionBanner(true, "ai_model_added_unverified", modelId.trim())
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

    fun sendPrompt(prompt: String, onSuccess: () -> Unit = {}) {
        if (_isSending.value || prompt.isBlank()) return
        viewModelScope.launch {
            _isSending.value = true
            try {
                val outcome = repository.sendAiPrompt(
                    prompt = prompt,
                    taskType = _selectedTaskType.value,
                    preferredProviderId = _preferredProviderId.value,
                    preferredModelId = _preferredModelId.value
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

    class Factory(
        private val repository: AiProviderRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return AiProviderViewModel(repository) as T
        }
    }
}
