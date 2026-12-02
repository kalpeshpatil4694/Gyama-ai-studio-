package com.gyama.app.data.repository

import com.gyama.app.core.ai.AdapterCommon
import com.gyama.app.core.ai.AiChatMessagePayload
import com.gyama.app.core.ai.AiProviderException
import com.gyama.app.core.ai.AiRequest
import com.gyama.app.core.ai.AiRoutingEngine
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.ai.ApiFormat
import com.gyama.app.core.ai.AuthType
import com.gyama.app.core.ai.BuiltInProviderCatalog
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.HealthCheckResult
import com.gyama.app.core.ai.ProviderAdapterRegistry
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.ai.ProviderSecurityValidator
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiChatMessageEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.OperationalKnowledgeEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID

data class AiProviderBundle(
    val provider: AiProviderEntity,
    val keys: List<AiApiKeyEntity>,
    val models: List<AiModelEntity>
) {
    val activeKeyCount: Int get() = keys.count { it.isEnabled }
    val enabledModelCount: Int get() = models.count { it.isEnabled }
    val defaultModel: AiModelEntity? get() = models.firstOrNull { it.isDefault && it.isEnabled } ?: models.firstOrNull { it.isEnabled }
    val isReadyForRequests: Boolean
        get() = provider.isEnabled &&
            !provider.isManuallyPaused &&
            activeKeyCount > 0 &&
            enabledModelCount > 0 &&
            (provider.freeTierStatus == FreeTierStatus.FREE_VERIFIED ||
                provider.freeTierStatus == FreeTierStatus.FREE_LIMITED ||
                (provider.freeTierStatus == FreeTierStatus.UNKNOWN && provider.allowUnknownCostApproval))
}

data class CustomProviderInput(
    val displayName: String,
    val baseUrl: String,
    val modelsEndpoint: String,
    val apiFormat: ApiFormat,
    val authType: AuthType,
    val customAuthHeaderName: String,
    val customHeadersRaw: String,
    val initialModelId: String,
    val officialDocsUrl: String = "",
    val apiKeyPageUrl: String = "",
    val supportsModelDiscovery: Boolean = false
)

class AiProviderRepository(
    private val db: GyamaDatabase,
    private val apiKeyManager: ApiKeyManager,
    private val adapterRegistry: ProviderAdapterRegistry = ProviderAdapterRegistry.default()
) {
    private val providerDao = db.aiProviderDao()
    private val keyDao = db.aiApiKeyDao()
    private val modelDao = db.aiModelDao()
    private val chatDao = db.aiChatDao()
    private val knowledgeDao = db.operationalKnowledgeDao()
    private val routingEngine = AiRoutingEngine(adapterRegistry, apiKeyManager)

    fun observeProviderBundles(): Flow<List<AiProviderBundle>> = combine(
        providerDao.observeAllProviders(),
        keyDao.observeAllKeys(),
        modelDao.observeAllModels()
    ) { providers, keys, models ->
        val keysByProvider = keys.groupBy { it.providerId }
        val modelsByProvider = models.groupBy { it.providerId }
        providers.map { provider ->
            AiProviderBundle(
                provider = provider,
                keys = keysByProvider[provider.id].orEmpty(),
                models = modelsByProvider[provider.id].orEmpty()
            )
        }
    }

    fun observeChatMessages(): Flow<List<AiChatMessageEntity>> = chatDao.observeMessages()

    fun observeOperationalKnowledge(): Flow<List<OperationalKnowledgeEntity>> = knowledgeDao.observeKnowledge()

    suspend fun seedBuiltInCatalogIfNeeded() {
        for (spec in BuiltInProviderCatalog.builtInProviders) {
            providerDao.insertIfAbsent(spec.provider)
            for (model in spec.starterModels) {
                modelDao.insertModelIfAbsent(model)
            }
        }
    }

    suspend fun addCustomProvider(input: CustomProviderInput): Result<String> {
        val parsedHeaders = ProviderSecurityValidator.parseHeadersText(input.customHeadersRaw)
            .getOrElse { return Result.failure(IllegalArgumentException("err_provider_header_invalid")) }

        val validation = ProviderSecurityValidator.validateCustomProviderInput(
            displayName = input.displayName,
            baseUrl = input.baseUrl,
            format = input.apiFormat,
            modelId = input.initialModelId,
            customHeaders = parsedHeaders,
            modelsEndpoint = input.modelsEndpoint
        )
        if (!validation.isValid) {
            return Result.failure(IllegalArgumentException(validation.errorKey ?: "err_provider_url_invalid"))
        }

        if (input.authType == AuthType.CUSTOM_HEADER && input.customAuthHeaderName.trim().isEmpty()) {
            return Result.failure(IllegalArgumentException("err_provider_header_invalid"))
        }

        val id = "custom_${UUID.randomUUID().toString().take(8)}"
        val existingCount = providerDao.getAllProvidersSnapshot().size
        val provider = AiProviderEntity(
            id = id,
            displayName = input.displayName.trim(),
            isBuiltIn = false,
            officialWebsiteUrl = input.baseUrl.trim(),
            officialDocsUrl = input.officialDocsUrl.trim(),
            apiKeyPageUrl = input.apiKeyPageUrl.trim(),
            baseUrl = input.baseUrl.trim().trimEnd('/'),
            modelsEndpoint = input.modelsEndpoint.trim(),
            apiFormat = input.apiFormat,
            authType = input.authType,
            customAuthHeaderName = input.customAuthHeaderName.trim(),
            nonSecretHeadersJson = AdapterCommon.serializeNonSecretHeaders(parsedHeaders),
            supportsModelDiscovery = input.supportsModelDiscovery && input.modelsEndpoint.isNotBlank(),
            freeTierStatus = FreeTierStatus.UNKNOWN,
            freeQuotaDocs = "User-added custom provider. Verify free-tier limits directly with this provider.",
            rateLimitDocs = "Check provider documentation for rate limits.",
            lastVerifiedDate = BuiltInProviderCatalog.LAST_VERIFIED_DATE,
            isEnabled = true,
            allowUnknownCostApproval = false,
            priorityOrder = (existingCount + 1) * 10
        )
        providerDao.upsertProvider(provider)
        modelDao.insertModelIfAbsent(
            AiModelEntity(
                providerId = id,
                modelId = input.initialModelId.trim(),
                displayName = input.initialModelId.trim(),
                supportsJsonMode = input.apiFormat != ApiFormat.CUSTOM_ADAPTER,
                supportsStreaming = false,
                isFreeVerified = false,
                isEnabled = true,
                isDefault = true,
                isDiscovered = false
            )
        )
        return Result.success(id)
    }

    suspend fun deleteCustomProvider(provider: AiProviderEntity) {
        if (provider.isBuiltIn) return
        val keys = keyDao.getKeysForProvider(provider.id)
        keys.forEach { apiKeyManager.deleteKey(it.id) }
        providerDao.deleteProvider(provider)
    }

    suspend fun toggleProviderEnabled(provider: AiProviderEntity, enabled: Boolean) {
        providerDao.updateProvider(provider.copy(isEnabled = enabled))
    }

    suspend fun toggleProviderPaused(provider: AiProviderEntity, paused: Boolean) {
        providerDao.updateProvider(provider.copy(isManuallyPaused = paused))
    }

    suspend fun setUnknownCostApproval(provider: AiProviderEntity, approved: Boolean) {
        providerDao.updateProvider(provider.copy(allowUnknownCostApproval = approved))
    }

    suspend fun moveProviderPriority(providerId: String, moveUp: Boolean) {
        val sorted = providerDao.getAllProvidersSnapshot().sortedBy { it.priorityOrder }.toMutableList()
        val index = sorted.indexOfFirst { it.id == providerId }
        if (index == -1) return
        val targetIndex = if (moveUp) index - 1 else index + 1
        if (targetIndex !in sorted.indices) return
        val swapped = sorted[index]
        sorted[index] = sorted[targetIndex]
        sorted[targetIndex] = swapped
        sorted.forEachIndexed { idx, item ->
            providerDao.updateProvider(item.copy(priorityOrder = (idx + 1) * 10))
        }
    }

    suspend fun addApiKey(providerId: String, nickname: String, rawSecret: String): Result<AiApiKeyEntity> {
        val cleanName = nickname.trim().ifEmpty { "API Key" }
        val keyId = "key_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val masked = apiKeyManager.saveKey(keyId, rawSecret)
            .getOrElse { return Result.failure(it) }
        val entity = AiApiKeyEntity(
            id = keyId,
            providerId = providerId,
            nickname = cleanName,
            maskedHint = masked,
            isEnabled = true,
            healthStatus = ProviderHealthStatus.NOT_CONNECTED
        )
        keyDao.upsertKey(entity)
        return Result.success(entity)
    }

    suspend fun replaceApiKey(key: AiApiKeyEntity, newRawSecret: String): Result<AiApiKeyEntity> {
        val masked = apiKeyManager.replaceKey(key.id, newRawSecret)
            .getOrElse { return Result.failure(it) }
        val updated = key.copy(
            maskedHint = masked,
            healthStatus = ProviderHealthStatus.NOT_CONNECTED,
            lastError = null
        )
        keyDao.updateKey(updated)
        return Result.success(updated)
    }

    suspend fun toggleApiKeyEnabled(key: AiApiKeyEntity, enabled: Boolean) {
        keyDao.updateKey(key.copy(isEnabled = enabled))
    }

    suspend fun deleteApiKey(key: AiApiKeyEntity) {
        apiKeyManager.deleteKey(key.id)
        keyDao.deleteKey(key)
    }

    suspend fun addManualModel(
        providerId: String,
        modelId: String,
        displayName: String = "",
        supportsVision: Boolean = false,
        supportsJson: Boolean = true,
        supportsTools: Boolean = false
    ): Result<Unit> {
        val cleanId = modelId.trim()
        if (cleanId.isEmpty() || cleanId.length > 160) {
            return Result.failure(IllegalArgumentException("err_model_id_required"))
        }
        val existing = modelDao.findByProviderAndModelId(providerId, cleanId)
        if (existing != null) {
            modelDao.updateModel(existing.copy(isEnabled = true))
            return Result.success(Unit)
        }
        val currentModels = modelDao.getModelsForProvider(providerId)
        modelDao.insertModelIfAbsent(
            AiModelEntity(
                providerId = providerId,
                modelId = cleanId,
                displayName = displayName.trim().ifEmpty { cleanId },
                supportsJsonMode = supportsJson,
                supportsVision = supportsVision,
                supportsTools = supportsTools,
                isEnabled = true,
                isDefault = currentModels.none { it.isDefault },
                isDiscovered = false
            )
        )
        return Result.success(Unit)
    }

    suspend fun toggleModelEnabled(model: AiModelEntity, enabled: Boolean) {
        modelDao.updateModel(model.copy(isEnabled = enabled))
    }

    suspend fun setDefaultModel(model: AiModelEntity) {
        modelDao.clearDefaultForProvider(model.providerId)
        modelDao.updateModel(model.copy(isDefault = true, isEnabled = true))
    }

    suspend fun deleteModel(model: AiModelEntity) {
        modelDao.deleteModel(model)
    }

    suspend fun testProviderConnection(providerId: String, specificKeyId: String? = null): HealthCheckResult {
        val provider = providerDao.getProviderById(providerId)
            ?: return HealthCheckResult(ProviderHealthStatus.UNKNOWN_STATUS, "Provider not found.")

        val keys = keyDao.getKeysForProvider(providerId)
        val targetKey = if (specificKeyId != null) {
            keys.firstOrNull { it.id == specificKeyId }
        } else {
            keys.firstOrNull { it.isEnabled && apiKeyManager.hasKey(it.id) } ?: keys.firstOrNull()
        }

        if (targetKey == null) {
            providerDao.updateProvider(
                provider.copy(
                    healthStatus = ProviderHealthStatus.NOT_CONNECTED,
                    lastError = "No API key added."
                )
            )
            return HealthCheckResult(ProviderHealthStatus.NOT_CONNECTED, "Add an API key first to test connection.")
        }

        val secret = apiKeyManager.getSecretForTransport(targetKey.id)
            ?: return HealthCheckResult(ProviderHealthStatus.INVALID_KEY, "Encrypted key not found. Please re-enter the key.")

        val models = modelDao.getModelsForProvider(providerId)
        val testModelId = models.firstOrNull { it.isDefault && it.isEnabled }?.modelId
            ?: models.firstOrNull { it.isEnabled }?.modelId

        val adapter = adapterRegistry.adapterFor(provider.apiFormat)
        val result = adapter.testConnection(provider, secret, testModelId)
        val now = System.currentTimeMillis()

        keyDao.updateKey(
            targetKey.copy(
                healthStatus = result.status,
                lastSuccessAt = if (result.status == ProviderHealthStatus.CONNECTED) now else targetKey.lastSuccessAt,
                lastError = if (result.status == ProviderHealthStatus.CONNECTED) null else result.message
            )
        )
        providerDao.updateProvider(
            provider.copy(
                healthStatus = result.status,
                providerReportedQuota = result.quotaHeader ?: provider.providerReportedQuota,
                lastSuccessAt = if (result.status == ProviderHealthStatus.CONNECTED) now else provider.lastSuccessAt,
                lastError = if (result.status == ProviderHealthStatus.CONNECTED) null else result.message
            )
        )
        return result
    }

    suspend fun discoverModelsForProvider(providerId: String): Result<Int> {
        val provider = providerDao.getProviderById(providerId)
            ?: return Result.failure(IllegalArgumentException("Provider not found"))

        val keys = keyDao.getKeysForProvider(providerId)
        val key = keys.firstOrNull { it.isEnabled && apiKeyManager.hasKey(it.id) }
            ?: return Result.failure(IllegalStateException("Add and enable an API key first."))
        val secret = apiKeyManager.getSecretForTransport(key.id)
            ?: return Result.failure(IllegalStateException("Encrypted key missing. Please re-add key."))

        val adapter = adapterRegistry.adapterFor(provider.apiFormat)
        val discoveredResult = adapter.discoverModels(provider, secret)
        return discoveredResult.fold(
            onSuccess = { list ->
                val existing = modelDao.getModelsForProvider(providerId)
                val hasDefault = existing.any { it.isDefault }
                var addedCount = 0
                list.forEachIndexed { idx, item ->
                    val found = modelDao.findByProviderAndModelId(providerId, item.modelId)
                    if (found == null) {
                        modelDao.insertModelIfAbsent(
                            AiModelEntity(
                                providerId = providerId,
                                modelId = item.modelId,
                                displayName = item.displayName,
                                contextWindow = item.contextWindow,
                                supportsJsonMode = item.supportsJsonMode,
                                supportsVision = item.supportsVision,
                                supportsTools = item.supportsTools,
                                supportsStreaming = item.supportsStreaming,
                                isFreeVerified = item.isFreeVerified,
                                isEnabled = idx < 6, // keep list tidy; user can toggle any discovered model
                                isDefault = !hasDefault && idx == 0,
                                isDiscovered = true,
                                lastTestStatus = ProviderHealthStatus.CONNECTED
                            )
                        )
                        addedCount++
                    }
                }
                providerDao.updateProvider(
                    provider.copy(
                        healthStatus = ProviderHealthStatus.CONNECTED,
                        lastSuccessAt = System.currentTimeMillis(),
                        lastError = null
                    )
                )
                Result.success(addedCount)
            },
            onFailure = { ex ->
                val aiEx = ex as? AiProviderException
                providerDao.updateProvider(
                    provider.copy(
                        healthStatus = aiEx?.healthStatus ?: ProviderHealthStatus.UNKNOWN_STATUS,
                        lastError = ex.message
                    )
                )
                Result.failure(ex)
            }
        )
    }

    suspend fun sendAiPrompt(
        prompt: String,
        taskType: AiTaskType,
        preferredProviderId: String? = null,
        preferredModelId: String? = null
    ): AiRoutingOutcome {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return AiRoutingOutcome.Failure("ai_empty_prompt", "Prompt cannot be empty.")
        }

        // Persist user message immediately
        chatDao.insertMessage(
            AiChatMessageEntity(
                role = "USER",
                content = cleanPrompt,
                taskType = taskType
            )
        )

        val recentHistory = chatDao.getRecentMessages(10)
            .reversed()
            .filter { it.role == "USER" || it.role == "ASSISTANT" }
            .dropLast(1)
            .map {
                AiChatMessagePayload(
                    role = if (it.role == "ASSISTANT") "assistant" else "user",
                    content = it.content
                )
            }

        val providers = providerDao.getAllProvidersSnapshot()
        val allKeys = providers.flatMap { keyDao.getKeysForProvider(it.id) }
        val allModels = modelDao.getAllModelsSnapshot()

        val outcome = routingEngine.routeAndExecute(
            providers = providers,
            keys = allKeys,
            models = allModels,
            request = AiRequest(
                prompt = cleanPrompt,
                history = recentHistory,
                taskType = taskType
            ),
            preferredProviderId = preferredProviderId,
            preferredModelId = preferredModelId
        )

        val now = System.currentTimeMillis()
        when (outcome) {
            is AiRoutingOutcome.Success -> {
                // Record any fallback failures honestly
                outcome.failedAttempts.forEach { fail ->
                    providerDao.getProviderById(fail.providerId)?.let { p ->
                        providerDao.updateProvider(
                            p.copy(
                                healthStatus = fail.status,
                                providerReportedQuota = fail.quotaHeader ?: p.providerReportedQuota,
                                lastError = fail.reason
                            )
                        )
                    }
                    knowledgeDao.insert(
                        OperationalKnowledgeEntity(
                            providerId = fail.providerId,
                            providerName = fail.providerName,
                            modelId = fail.modelId,
                            taskType = taskType,
                            succeeded = false,
                            summary = "Fallback triggered on ${fail.providerName}/${fail.modelId}",
                            failureReason = fail.reason
                        )
                    )
                }

                // Update winning provider & key stats
                providerDao.updateProvider(
                    outcome.usedProvider.copy(
                        healthStatus = ProviderHealthStatus.CONNECTED,
                        requestCountEstimate = outcome.usedProvider.requestCountEstimate + 1,
                        totalTokensReported = outcome.usedProvider.totalTokensReported + (outcome.response.totalTokens ?: 0),
                        providerReportedQuota = outcome.response.providerQuotaHeader ?: outcome.usedProvider.providerReportedQuota,
                        lastSuccessAt = now,
                        lastError = null
                    )
                )
                keyDao.updateKey(
                    outcome.usedKey.copy(
                        healthStatus = ProviderHealthStatus.CONNECTED,
                        lastSuccessAt = now,
                        lastError = null
                    )
                )
                modelDao.updateModel(outcome.usedModel.copy(lastTestStatus = ProviderHealthStatus.CONNECTED))

                // Persist assistant reply
                chatDao.insertMessage(
                    AiChatMessageEntity(
                        role = "ASSISTANT",
                        content = outcome.response.text,
                        providerId = outcome.response.providerId,
                        providerName = outcome.response.providerName,
                        modelId = outcome.response.modelId,
                        taskType = taskType,
                        totalTokens = outcome.response.totalTokens
                    )
                )

                // Record operational knowledge
                knowledgeDao.insert(
                    OperationalKnowledgeEntity(
                        providerId = outcome.response.providerId,
                        providerName = outcome.response.providerName,
                        modelId = outcome.response.modelId,
                        taskType = taskType,
                        succeeded = true,
                        summary = "Succeeded for ${taskType.name} via ${outcome.response.providerName} (${outcome.response.modelId})"
                    )
                )
            }
            is AiRoutingOutcome.Failure -> {
                outcome.failedAttempts.forEach { fail ->
                    providerDao.getProviderById(fail.providerId)?.let { p ->
                        providerDao.updateProvider(
                            p.copy(
                                healthStatus = fail.status,
                                providerReportedQuota = fail.quotaHeader ?: p.providerReportedQuota,
                                lastError = fail.reason
                            )
                        )
                    }
                    keyDao.getKeyById(fail.keyId)?.let { k ->
                        keyDao.updateKey(k.copy(healthStatus = fail.status, lastError = fail.reason))
                    }
                    knowledgeDao.insert(
                        OperationalKnowledgeEntity(
                            providerId = fail.providerId,
                            providerName = fail.providerName,
                            modelId = fail.modelId,
                            taskType = taskType,
                            succeeded = false,
                            summary = "Failed for ${taskType.name} on ${fail.providerName}",
                            failureReason = fail.reason
                        )
                    )
                }

                chatDao.insertMessage(
                    AiChatMessageEntity(
                        role = "ERROR",
                        content = outcome.detailMessage,
                        taskType = taskType
                    )
                )
            }
        }
        return outcome
    }

    suspend fun clearChatHistory() {
        chatDao.clearHistory()
    }

    suspend fun toggleKnowledgeVerified(entry: OperationalKnowledgeEntity) {
        knowledgeDao.update(entry.copy(isUserVerified = !entry.isUserVerified))
    }

    suspend fun deleteKnowledgeEntry(entry: OperationalKnowledgeEntity) {
        knowledgeDao.delete(entry)
    }

    suspend fun clearAllKnowledge() {
        knowledgeDao.clearAll()
    }
}
