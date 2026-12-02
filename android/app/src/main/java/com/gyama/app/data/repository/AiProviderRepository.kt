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
import com.gyama.app.core.ai.ConnectionCheckStage
import com.gyama.app.core.ai.CostClassification
import com.gyama.app.core.ai.FreeCostPolicyValidator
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
    val models: List<AiModelEntity>,
    val verifiedSecretKeyIds: Set<String> = emptySet(),
    val isSecureStorageAvailable: Boolean = true
) {
    val activeKeyCount: Int
        get() = keys.count { it.isEnabled && it.id in verifiedSecretKeyIds }

    val missingSecretKeyCount: Int
        get() = keys.count { it.isEnabled && it.id !in verifiedSecretKeyIds }

    val enabledModelCount: Int
        get() = models.count { it.isEnabled }

    val verifiedFreeModelCount: Int
        get() = models.count { it.isEnabled && FreeCostPolicyValidator.evaluate(provider, it).eligibleForAutoRouting }

    val defaultModel: AiModelEntity?
        get() = models.firstOrNull {
            it.isDefault && it.isEnabled && FreeCostPolicyValidator.evaluate(provider, it).eligibleForAutoRouting
        } ?: models.firstOrNull {
            it.isEnabled && FreeCostPolicyValidator.evaluate(provider, it).eligibleForAutoRouting
        }

    val defaultModelCostClassification: CostClassification
        get() = defaultModel?.let { FreeCostPolicyValidator.evaluate(provider, it).classification }
            ?: if (provider.freeTierStatus == FreeTierStatus.PAID_ONLY) CostClassification.PAID_ONLY
            else CostClassification.UNKNOWN_COST

    /**
     * Strict readiness check: requires available encrypted storage, at least one enabled key
     * with an ACTUAL stored secret in encrypted storage, and at least one verified-free model.
     */
    val isReadyForRequests: Boolean
        get() = isSecureStorageAvailable &&
            provider.isEnabled &&
            !provider.isManuallyPaused &&
            ProviderSecurityValidator.isProtocolSupportedForExecution(provider.apiFormat) &&
            activeKeyCount > 0 &&
            verifiedFreeModelCount > 0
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

    fun isSecureStorageAvailable(): Boolean = apiKeyManager.isSecureStorageAvailable()

    fun observeProviderBundles(): Flow<List<AiProviderBundle>> = combine(
        providerDao.observeAllProviders(),
        keyDao.observeAllKeys(),
        modelDao.observeAllModels()
    ) { providers, keys, models ->
        val storageOk = apiKeyManager.isSecureStorageAvailable()
        val keysByProvider = keys.groupBy { it.providerId }
        val modelsByProvider = models.groupBy { it.providerId }
        providers.map { provider ->
            val pKeys = keysByProvider[provider.id].orEmpty()
            val verifiedKeyIds = if (storageOk) {
                pKeys.filter { apiKeyManager.hasKey(it.id) }.map { it.id }.toSet()
            } else {
                emptySet()
            }
            AiProviderBundle(
                provider = provider,
                keys = pKeys,
                models = modelsByProvider[provider.id].orEmpty(),
                verifiedSecretKeyIds = verifiedKeyIds,
                isSecureStorageAvailable = storageOk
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
            modelsEndpoint = input.modelsEndpoint,
            authType = input.authType,
            customAuthHeaderName = input.customAuthHeaderName
        )
        if (!validation.isValid) {
            return Result.failure(IllegalArgumentException(validation.errorKey ?: "err_provider_url_invalid"))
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
            freeQuotaDocs = "Custom provider: cost cannot be verified automatically and is blocked from auto-routing under Zero-Cost Policy.",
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
                supportsJsonMode = true,
                supportsVision = false,
                supportsTools = false,
                supportsStreaming = false,
                isFreeVerified = false, // Custom providers are NEVER verified free automatically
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

    /**
     * Adds a manually entered Model ID. Applies the exact same FreeCostPolicyValidator
     * checks as catalog and discovered models so unverified/paid IDs are never marked free.
     */
    suspend fun addManualModel(
        providerId: String,
        modelId: String,
        displayName: String = "",
        supportsJson: Boolean = true
    ): Result<Boolean> {
        val cleanId = modelId.trim()
        if (cleanId.isEmpty() || cleanId.length > 160) {
            return Result.failure(IllegalArgumentException("err_model_id_required"))
        }
        val provider = providerDao.getProviderById(providerId)
            ?: return Result.failure(IllegalArgumentException("err_provider_url_invalid"))

        val isFreeVerified = FreeCostPolicyValidator.isKnownVerifiedFreeModel(
            providerId = provider.id,
            baseUrl = provider.baseUrl,
            modelId = cleanId,
            isBuiltIn = provider.isBuiltIn
        )

        val existing = modelDao.findByProviderAndModelId(providerId, cleanId)
        if (existing != null) {
            modelDao.updateModel(
                existing.copy(
                    isEnabled = true,
                    isFreeVerified = isFreeVerified,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false
                )
            )
            return Result.success(isFreeVerified)
        }
        val currentModels = modelDao.getModelsForProvider(providerId)
        modelDao.insertModelIfAbsent(
            AiModelEntity(
                providerId = providerId,
                modelId = cleanId,
                displayName = displayName.trim().ifEmpty { cleanId },
                supportsJsonMode = supportsJson,
                supportsVision = false,
                supportsTools = false,
                supportsStreaming = false,
                isFreeVerified = isFreeVerified,
                isEnabled = true,
                isDefault = isFreeVerified && currentModels.none { it.isDefault },
                isDiscovered = false
            )
        )
        return Result.success(isFreeVerified)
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
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return HealthCheckResult(
                status = ProviderHealthStatus.UNKNOWN_STATUS,
                message = "Encrypted key storage is unavailable on this device.",
                stage = ConnectionCheckStage.FAILED
            )
        }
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
            return HealthCheckResult(
                status = ProviderHealthStatus.NOT_CONNECTED,
                message = "Add an API key first to test connection.",
                stage = ConnectionCheckStage.CONFIG_VALID,
                configValid = true
            )
        }

        val secret = apiKeyManager.getSecretForTransport(targetKey.id)
            ?: return HealthCheckResult(
                status = ProviderHealthStatus.INVALID_KEY,
                message = "Stored encrypted secret is missing for '${targetKey.nickname}'. Please re-enter or delete this key.",
                stage = ConnectionCheckStage.FAILED,
                configValid = true
            )

        val adapter = adapterRegistry.adapterFor(provider.apiFormat)
        val result = adapter.testConnection(provider, secret)
        val now = System.currentTimeMillis()
        val safeMsg = ApiKeyManager.redactSecrets(result.message, secret)

        keyDao.updateKey(
            targetKey.copy(
                healthStatus = result.status,
                lastSuccessAt = if (result.credentialsAccepted) now else targetKey.lastSuccessAt,
                lastError = if (result.credentialsAccepted) null else safeMsg
            )
        )
        providerDao.updateProvider(
            provider.copy(
                healthStatus = result.status,
                providerReportedQuota = result.quotaHeader ?: provider.providerReportedQuota,
                lastSuccessAt = if (result.credentialsAccepted) now else provider.lastSuccessAt,
                lastError = if (result.credentialsAccepted) null else safeMsg
            )
        )
        return result.copy(message = safeMsg)
    }

    suspend fun testFreeInference(providerId: String): HealthCheckResult {
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return HealthCheckResult(
                status = ProviderHealthStatus.UNKNOWN_STATUS,
                message = "Encrypted key storage is unavailable on this device.",
                stage = ConnectionCheckStage.FAILED
            )
        }
        val provider = providerDao.getProviderById(providerId)
            ?: return HealthCheckResult(ProviderHealthStatus.UNKNOWN_STATUS, "Provider not found.")

        val keys = keyDao.getKeysForProvider(providerId)
        val targetKey = keys.firstOrNull { it.isEnabled && apiKeyManager.hasKey(it.id) }
            ?: return HealthCheckResult(ProviderHealthStatus.NOT_CONNECTED, "No active encrypted API key found.")

        val secret = apiKeyManager.getSecretForTransport(targetKey.id)
            ?: return HealthCheckResult(ProviderHealthStatus.INVALID_KEY, "Stored encrypted secret is missing.")

        val models = modelDao.getModelsForProvider(providerId)
        val freeModel = models.firstOrNull {
            it.isDefault && it.isEnabled && FreeCostPolicyValidator.evaluate(provider, it).eligibleForAutoRouting
        } ?: models.firstOrNull {
            it.isEnabled && FreeCostPolicyValidator.evaluate(provider, it).eligibleForAutoRouting
        } ?: return HealthCheckResult(
            status = ProviderHealthStatus.MODEL_UNAVAILABLE,
            message = "No verified-free model is enabled for ${provider.displayName}. Unknown-cost or paid inference tests are blocked.",
            stage = ConnectionCheckStage.FAILED,
            configValid = true
        )

        val adapter = adapterRegistry.adapterFor(provider.apiFormat)
        val result = adapter.testFreeInference(provider, secret, freeModel)
        val now = System.currentTimeMillis()
        val safeMsg = ApiKeyManager.redactSecrets(result.message, secret)

        providerDao.updateProvider(
            provider.copy(
                healthStatus = result.status,
                providerReportedQuota = result.quotaHeader ?: provider.providerReportedQuota,
                lastSuccessAt = if (result.inferenceSucceeded) now else provider.lastSuccessAt,
                lastError = if (result.inferenceSucceeded) null else safeMsg
            )
        )
        modelDao.updateModel(freeModel.copy(lastTestStatus = result.status))
        return result.copy(message = safeMsg)
    }

    suspend fun discoverModelsForProvider(providerId: String): Result<Int> {
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return Result.failure(IllegalStateException("err_secure_storage_unavailable"))
        }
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
                                supportsVision = false,
                                supportsTools = false,
                                supportsStreaming = false,
                                isFreeVerified = item.isFreeVerified,
                                isEnabled = item.isFreeVerified && idx < 6,
                                isDefault = !hasDefault && item.isFreeVerified && idx == 0,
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
                val safeMsg = ApiKeyManager.redactSecrets(ex.message ?: "Model discovery failed.", secret)
                providerDao.updateProvider(
                    provider.copy(
                        healthStatus = aiEx?.healthStatus ?: ProviderHealthStatus.UNKNOWN_STATUS,
                        lastError = safeMsg
                    )
                )
                Result.failure(IllegalStateException(safeMsg))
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

        val providers = providerDao.getAllProvidersSnapshot()
        val allKeys = providers.flatMap { keyDao.getKeysForProvider(it.id) }
        val allModels = modelDao.getAllModelsSnapshot()

        // Persist user message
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

                knowledgeDao.insert(
                    OperationalKnowledgeEntity(
                        providerId = outcome.response.providerId,
                        providerName = outcome.response.providerName,
                        modelId = outcome.response.modelId,
                        taskType = taskType,
                        succeeded = true,
                        summary = "Succeeded [${outcome.costClassification.name}] for ${taskType.name} via ${outcome.response.providerName} (${outcome.response.modelId})"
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
                            summary = "Failed for ${taskType.name} on ${fail.providerName}/${fail.modelId}",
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
