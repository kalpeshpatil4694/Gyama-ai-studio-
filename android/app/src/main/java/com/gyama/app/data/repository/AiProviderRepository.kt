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
import com.gyama.app.core.ai.EntitlementPlanType
import com.gyama.app.core.ai.EntitlementVerificationStatus
import com.gyama.app.core.ai.FreeCostPolicyValidator
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.HealthCheckResult
import com.gyama.app.core.ai.ModelAvailabilityStatus
import com.gyama.app.core.ai.ModelCapabilityTestResult
import com.gyama.app.core.ai.ModelPolicyEngine
import com.gyama.app.core.ai.ModelPolicyEvaluation
import com.gyama.app.core.ai.ProviderAdapterRegistry
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.ai.ProviderIdentifier
import com.gyama.app.core.ai.ProviderSecurityValidator
import com.gyama.app.core.ai.QuotaManager
import com.gyama.app.core.ai.QuotaSnapshot
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiChatMessageEntity
import com.gyama.app.data.local.entity.AiEntitlementEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.AiQuotaUsageEntity
import com.gyama.app.data.local.entity.OperationalKnowledgeEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID

data class AiProviderBundle(
    val provider: AiProviderEntity,
    val keys: List<AiApiKeyEntity>,
    val models: List<AiModelEntity>,
    val verifiedSecretKeyIds: Set<String> = emptySet(),
    val isSecureStorageAvailable: Boolean = true,
    val entitlements: List<AiEntitlementEntity> = emptyList(),
    val usageRecords: List<AiQuotaUsageEntity> = emptyList(),
    val quotaSnapshot: QuotaSnapshot? = null,
    val modelEvaluations: Map<String, ModelPolicyEvaluation> = emptyMap()
) {
    val activeKeyCount: Int
        get() = keys.count { it.isEnabled && it.id in verifiedSecretKeyIds }

    val missingSecretKeyCount: Int
        get() = keys.count { it.isEnabled && it.id !in verifiedSecretKeyIds }

    /**
     * Honest connection status derived from actual encrypted key availability + stored check state.
     * Prevents stale CONNECTED state when no active encrypted key exists.
     */
    val effectiveHealthStatus: ProviderHealthStatus
        get() = when {
            !isSecureStorageAvailable -> ProviderHealthStatus.UNKNOWN_STATUS
            activeKeyCount == 0 -> ProviderHealthStatus.NOT_CONNECTED
            else -> provider.healthStatus
        }

    val enabledModelCount: Int
        get() = models.count { it.isEnabled }

    val verifiedFreeModelCount: Int
        get() = models.count {
            it.isEnabled && (
                FreeCostPolicyValidator.evaluate(provider, it).eligibleForAutoRouting ||
                    modelEvaluations[it.modelId]?.status == ModelAvailabilityStatus.READY_FREE_QUOTA
                )
        }

    val readyModelCount: Int
        get() = models.count { m ->
            m.isEnabled && modelEvaluations[m.modelId]?.let {
                it.status == ModelAvailabilityStatus.READY_FREE_QUOTA ||
                    it.status == ModelAvailabilityStatus.READY_SUBSCRIPTION ||
                    it.status == ModelAvailabilityStatus.READY_CREDITS ||
                    (it.status == ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED && it.eligibleForAutoRouting)
            } == true
        }

    val checkingModelCount: Int
        get() = models.count { m ->
            modelEvaluations[m.modelId]?.status == ModelAvailabilityStatus.UNKNOWN_CHECKING
        }

    val blockedOrUnavailableModelCount: Int
        get() = (models.size - readyModelCount - checkingModelCount).coerceAtLeast(0)

    val defaultModel: AiModelEntity?
        get() = models.firstOrNull { m ->
            m.isDefault && m.isEnabled && (modelEvaluations[m.modelId]?.eligibleForAutoRouting == true ||
                FreeCostPolicyValidator.evaluate(provider, m).eligibleForAutoRouting)
        } ?: models.firstOrNull { m ->
            m.isEnabled && (modelEvaluations[m.modelId]?.eligibleForAutoRouting == true ||
                FreeCostPolicyValidator.evaluate(provider, m).eligibleForAutoRouting)
        }

    val defaultModelCostClassification: CostClassification
        get() = defaultModel?.let { m ->
            modelEvaluations[m.modelId]?.legacyCostClassification
                ?: FreeCostPolicyValidator.evaluate(provider, m).classification
        } ?: if (provider.freeTierStatus == FreeTierStatus.PAID_ONLY) CostClassification.PAID_ONLY
        else CostClassification.UNKNOWN_COST

    val isReadyForRequests: Boolean
        get() = isSecureStorageAvailable &&
            provider.isEnabled &&
            !provider.isManuallyPaused &&
            ProviderSecurityValidator.isProtocolSupportedForExecution(provider.apiFormat) &&
            activeKeyCount > 0 &&
            readyModelCount > 0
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

data class UniversalKeyOnboardingResult(
    val providerId: String,
    val providerName: String,
    val keyEntity: AiApiKeyEntity,
    val healthCheck: HealthCheckResult,
    val discoveredModelsCount: Int,
    val identificationReason: String
)

class AiProviderRepository(
    private val db: GyamaDatabase,
    private val apiKeyManager: ApiKeyManager,
    private val adapterRegistry: ProviderAdapterRegistry = ProviderAdapterRegistry.default()
) {
    private val providerDao = db.aiProviderDao()
    private val keyDao = db.aiApiKeyDao()
    private val modelDao = db.aiModelDao()
    private val entitlementDao = db.aiEntitlementDao()
    private val quotaUsageDao = db.aiQuotaUsageDao()
    private val chatDao = db.aiChatDao()
    private val knowledgeDao = db.operationalKnowledgeDao()
    val quotaManager = QuotaManager(quotaUsageDao)
    private val routingEngine = AiRoutingEngine(adapterRegistry, apiKeyManager, quotaManager)

    fun isSecureStorageAvailable(): Boolean = apiKeyManager.isSecureStorageAvailable()

    fun observeProviderBundles(): Flow<List<AiProviderBundle>> = combine(
        providerDao.observeAllProviders(),
        keyDao.observeAllKeys(),
        modelDao.observeAllModels(),
        entitlementDao.observeAllEntitlements(),
        quotaUsageDao.observeAllQuotaUsage()
    ) { providers, keys, models, entitlements, usages ->
        val storageOk = apiKeyManager.isSecureStorageAvailable()
        val keysByProvider = keys.groupBy { it.providerId }
        val modelsByProvider = models.groupBy { it.providerId }
        val entByProvider = entitlements.groupBy { it.providerId }
        val usageByProvider = usages.groupBy { it.providerId }
        val now = System.currentTimeMillis()

        providers.map { provider ->
            val pKeys = keysByProvider[provider.id].orEmpty()
            val verifiedKeyIds = if (storageOk) {
                pKeys.filter { apiKeyManager.hasKey(it.id) }.map { it.id }.toSet()
            } else {
                emptySet()
            }
            val activeKeyExists = pKeys.any { it.isEnabled && it.id in verifiedKeyIds }
            val pModels = modelsByProvider[provider.id].orEmpty()
            val pEnts = entByProvider[provider.id].orEmpty()
            val pUsage = usageByProvider[provider.id].orEmpty()

            val effectiveProvider = if (!activeKeyExists && provider.healthStatus == ProviderHealthStatus.CONNECTED) {
                provider.copy(healthStatus = ProviderHealthStatus.NOT_CONNECTED)
            } else {
                provider
            }

            val evals = pModels.associate { m ->
                m.modelId to ModelPolicyEngine.evaluateModel(
                    provider = effectiveProvider,
                    model = m,
                    entitlements = pEnts,
                    usageRecords = pUsage,
                    hasValidKey = activeKeyExists,
                    nowMillis = now
                )
            }

            AiProviderBundle(
                provider = effectiveProvider,
                keys = pKeys,
                models = pModels,
                verifiedSecretKeyIds = verifiedKeyIds,
                isSecureStorageAvailable = storageOk,
                entitlements = pEnts,
                usageRecords = pUsage,
                quotaSnapshot = quotaManager.buildQuotaSnapshot(effectiveProvider, pUsage, now),
                modelEvaluations = evals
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
        reconcileAllProviderHealthStates()
    }

    /**
     * Ensures persisted provider health statuses never falsely stay CONNECTED
     * when keys are missing, deleted, disabled, or encrypted storage lost secrets on restore.
     */
    suspend fun reconcileAllProviderHealthStates() {
        val storageOk = apiKeyManager.isSecureStorageAvailable()
        val providers = providerDao.getAllProvidersSnapshot()
        for (provider in providers) {
            reconcileProviderHealthState(provider, storageOk)
        }
    }

    private suspend fun reconcileProviderHealthState(
        provider: AiProviderEntity,
        storageOk: Boolean = apiKeyManager.isSecureStorageAvailable()
    ) {
        val keys = keyDao.getKeysForProvider(provider.id)
        val hasActiveSecret = storageOk && keys.any { it.isEnabled && apiKeyManager.hasKey(it.id) }
        if (!hasActiveSecret && provider.healthStatus != ProviderHealthStatus.NOT_CONNECTED) {
            providerDao.updateProvider(
                provider.copy(
                    healthStatus = ProviderHealthStatus.NOT_CONNECTED,
                    lastError = if (keys.isNotEmpty() && !storageOk) "Encrypted key storage unavailable." else null
                )
            )
        }
    }

    /**
     * Universal One-Key Onboarding:
     * Identifies provider from API key pattern, saves encrypted key, runs non-billable connection test,
     * discovers models automatically, and evaluates every model independently.
     */
    suspend fun submitUniversalApiKey(
        rawSecret: String,
        nickname: String = "",
        explicitProviderId: String? = null
    ): Result<UniversalKeyOnboardingResult> {
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return Result.failure(IllegalStateException("err_secure_storage_unavailable"))
        }
        val cleanSecret = rawSecret.trim()
        if (cleanSecret.length < 8) {
            return Result.failure(IllegalArgumentException("err_api_key_invalid"))
        }

        seedBuiltInCatalogIfNeeded()

        val candidates = if (!explicitProviderId.isNullOrBlank()) {
            val p = providerDao.getProviderById(explicitProviderId)
                ?: return Result.failure(IllegalArgumentException("Provider not found"))
            listOf(
                com.gyama.app.core.ai.ProviderIdentificationCandidate(
                    providerId = p.id,
                    displayName = p.displayName,
                    confidence = "EXPLICIT",
                    reason = "Selected by user."
                )
            )
        } else {
            ProviderIdentifier.identifyFromApiKey(cleanSecret)
        }

        if (candidates.isEmpty()) {
            return Result.failure(IllegalArgumentException("Could not identify AI provider from key."))
        }

        // For ambiguous keys (multiple candidates), probe non-billable /models before committing
        var chosenCandidate = candidates.first()
        var preflightHealth: HealthCheckResult? = null
        if (explicitProviderId == null && candidates.size > 1) {
            for (candidate in candidates) {
                val p = providerDao.getProviderById(candidate.providerId) ?: continue
                val adapter = adapterRegistry.adapterFor(p.apiFormat)
                val check = adapter.testConnection(p, cleanSecret)
                if (check.credentialsAccepted || check.status == ProviderHealthStatus.CONNECTED) {
                    chosenCandidate = candidate
                    preflightHealth = check
                    break
                }
            }
        }

        val provider = providerDao.getProviderById(chosenCandidate.providerId)
            ?: return Result.failure(IllegalArgumentException("Provider ${chosenCandidate.providerId} not found"))

        if (!provider.isEnabled) {
            providerDao.updateProvider(provider.copy(isEnabled = true))
        }

        val keyLabel = nickname.trim().ifEmpty { "${provider.displayName} Key" }
        val keyEntity = addApiKey(provider.id, keyLabel, cleanSecret, autoVerify = false)
            .getOrElse { return Result.failure(it) }

        val healthCheck = preflightHealth ?: testProviderConnection(provider.id, keyEntity.id)
        var discoveredCount = 0
        if ((healthCheck.credentialsAccepted || healthCheck.status == ProviderHealthStatus.CONNECTED) &&
            provider.supportsModelDiscovery
        ) {
            discoveredCount = discoverModelsForProvider(provider.id).getOrDefault(0)
        } else {
            reclassifyProviderModels(provider.id)
        }

        return Result.success(
            UniversalKeyOnboardingResult(
                providerId = provider.id,
                providerName = provider.displayName,
                keyEntity = keyDao.getKeyById(keyEntity.id) ?: keyEntity,
                healthCheck = healthCheck,
                discoveredModelsCount = discoveredCount,
                identificationReason = chosenCandidate.reason
            )
        )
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
            freeQuotaDocs = "Custom provider: verify pricing or register a Free Plan, Subscription, Credits, or Paid Cap.",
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
                modelFamily = AdapterCommon.inferModelFamily(input.initialModelId.trim()),
                supportedEndpoint = if (input.apiFormat == ApiFormat.GEMINI_COMPATIBLE) ":generateContent" else "/chat/completions",
                supportsJsonMode = true,
                supportsVision = false,
                supportsTools = false,
                supportsStreaming = false,
                isFreeVerified = false,
                isEnabled = true,
                isDefault = true,
                isDiscovered = false,
                availabilityStatus = ModelAvailabilityStatus.UNKNOWN_CHECKING,
                statusReason = "Pending entitlement, pricing, or model verification."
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
        reclassifyProviderModels(provider.id)
    }

    suspend fun setProviderPaidPolicy(
        providerId: String,
        enabled: Boolean,
        maxSpendUsd: Double,
        period: String = "MONTHLY",
        perTaskLimitUsd: Double = 0.0
    ) {
        val provider = providerDao.getProviderById(providerId) ?: return
        val updated = provider.copy(
            paidUsageEnabled = enabled && maxSpendUsd > 0.0,
            paidMaxSpendUsd = maxSpendUsd.coerceAtLeast(0.0),
            paidPeriod = period,
            paidPerTaskLimitUsd = perTaskLimitUsd.coerceAtLeast(0.0)
        )
        providerDao.updateProvider(updated)
        reclassifyProviderModels(providerId)
    }

    suspend fun disableAllPaidUsageImmediately() {
        val providers = providerDao.getAllProvidersSnapshot()
        for (p in providers) {
            if (p.paidUsageEnabled) {
                providerDao.updateProvider(p.copy(paidUsageEnabled = false))
            }
            val models = modelDao.getModelsForProvider(p.id)
            for (m in models) {
                if (m.paidUsageApproved) {
                    modelDao.updateModel(m.copy(paidUsageApproved = false))
                }
            }
            reclassifyProviderModels(p.id)
        }
    }

    suspend fun setModelPaidApproval(model: AiModelEntity, approved: Boolean, maxSpendUsd: Double) {
        modelDao.updateModel(
            model.copy(
                paidUsageApproved = approved && maxSpendUsd > 0.0,
                paidMaxSpendUsd = maxSpendUsd.coerceAtLeast(0.0)
            )
        )
        reclassifyProviderModels(model.providerId)
    }

    suspend fun updateModelPricing(
        model: AiModelEntity,
        inputPricePerMillionUsd: Double?,
        outputPricePerMillionUsd: Double?,
        freeTierEligible: Boolean?
    ) {
        modelDao.updateModel(
            model.copy(
                inputPricePerMillionUsd = inputPricePerMillionUsd,
                outputPricePerMillionUsd = outputPricePerMillionUsd,
                freeTierEligible = freeTierEligible,
                isFreeVerified = freeTierEligible == true && FreeCostPolicyValidator.isKnownVerifiedFreeModel(
                    model.providerId, "", model.modelId, true
                ) || model.isFreeVerified
            )
        )
        reclassifyProviderModels(model.providerId)
    }

    suspend fun addOrUpdateEntitlement(
        providerId: String,
        planType: EntitlementPlanType,
        planName: String,
        verificationStatus: EntitlementVerificationStatus,
        verificationSource: String = if (verificationStatus == EntitlementVerificationStatus.API_VERIFIED) "PROVIDER_API" else "USER_DECLARED",
        includedModelsCsv: String = "*",
        includedUsageSummary: String = "",
        restrictionsNote: String = "",
        resetPeriod: String = "MONTHLY",
        creditsRemainingUsd: Double? = null,
        validUntil: Long? = null
    ): Long {
        val now = System.currentTimeMillis()
        val id = entitlementDao.upsertEntitlement(
            AiEntitlementEntity(
                providerId = providerId,
                planType = planType,
                planName = planName.trim().ifEmpty { planType.name },
                verificationSource = verificationSource,
                verificationStatus = verificationStatus,
                validFrom = now,
                validUntil = validUntil,
                includedModelsCsv = includedModelsCsv.trim().ifEmpty { "*" },
                includedUsageSummary = includedUsageSummary.trim(),
                restrictionsNote = restrictionsNote.trim(),
                resetPeriod = resetPeriod,
                creditsRemainingUsd = creditsRemainingUsd,
                createdAt = now,
                updatedAt = now
            )
        )
        providerDao.getProviderById(providerId)?.let { p ->
            providerDao.updateProvider(
                p.copy(
                    accountPlanName = planName.trim().ifEmpty { p.accountPlanName },
                    accountCreditsRemainingUsd = creditsRemainingUsd ?: p.accountCreditsRemainingUsd
                )
            )
        }
        reclassifyProviderModels(providerId)
        return id
    }

    suspend fun deleteEntitlement(entitlement: AiEntitlementEntity) {
        entitlementDao.deleteEntitlement(entitlement)
        reclassifyProviderModels(entitlement.providerId)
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

    suspend fun addApiKey(
        providerId: String,
        nickname: String,
        rawSecret: String,
        autoVerify: Boolean = false
    ): Result<AiApiKeyEntity> {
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
        providerDao.getProviderById(providerId)?.let { p ->
            if (!p.isEnabled) providerDao.updateProvider(p.copy(isEnabled = true))
        }
        if (autoVerify) {
            testProviderConnection(providerId, keyId)
        }
        return Result.success(keyDao.getKeyById(keyId) ?: entity)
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
        providerDao.getProviderById(key.providerId)?.let { reconcileProviderHealthState(it) }
        return Result.success(updated)
    }

    suspend fun toggleApiKeyEnabled(key: AiApiKeyEntity, enabled: Boolean) {
        keyDao.updateKey(key.copy(isEnabled = enabled))
        providerDao.getProviderById(key.providerId)?.let { reconcileProviderHealthState(it) }
    }

    suspend fun deleteApiKey(key: AiApiKeyEntity) {
        apiKeyManager.deleteKey(key.id)
        keyDao.deleteKey(key)
        providerDao.getProviderById(key.providerId)?.let { reconcileProviderHealthState(it) }
    }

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
                    freeTierEligible = if (isFreeVerified) true else existing.freeTierEligible,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false
                )
            )
            reclassifyProviderModels(providerId)
            return Result.success(isFreeVerified)
        }
        val currentModels = modelDao.getModelsForProvider(providerId)
        modelDao.insertModelIfAbsent(
            AiModelEntity(
                providerId = providerId,
                modelId = cleanId,
                displayName = displayName.trim().ifEmpty { cleanId },
                modelFamily = AdapterCommon.inferModelFamily(cleanId),
                freeTierEligible = if (isFreeVerified) true else null,
                supportedEndpoint = if (provider.apiFormat == ApiFormat.GEMINI_COMPATIBLE) {
                    "/models/${cleanId.removePrefix("models/")}:generateContent"
                } else if (provider.apiFormat == ApiFormat.ANTHROPIC_COMPATIBLE) {
                    "/messages"
                } else {
                    "/chat/completions"
                },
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
        reclassifyProviderModels(providerId)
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
        if (secret == null) {
            keyDao.updateKey(
                targetKey.copy(
                    healthStatus = ProviderHealthStatus.INVALID_KEY,
                    lastError = "Stored encrypted secret missing on device."
                )
            )
            reconcileProviderHealthState(provider)
            return HealthCheckResult(
                status = ProviderHealthStatus.INVALID_KEY,
                message = "Stored encrypted secret is missing for '${targetKey.nickname}'. Please re-enter or delete this key.",
                stage = ConnectionCheckStage.FAILED,
                configValid = true
            )
        }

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

        // Update OpenRouter / provider-verified account plan & credits if returned
        if (result.accountPlanName != null || result.creditsRemainingUsd != null) {
            val existingEnts = entitlementDao.getEntitlementsForProvider(provider.id)
                .filter { it.verificationStatus == EntitlementVerificationStatus.API_VERIFIED }
            if (existingEnts.isEmpty()) {
                val planType = if (result.creditsRemainingUsd != null && result.creditsRemainingUsd > 0.0) {
                    EntitlementPlanType.PREPAID_CREDITS
                } else {
                    EntitlementPlanType.FREE_PLAN
                }
                entitlementDao.upsertEntitlement(
                    AiEntitlementEntity(
                        providerId = provider.id,
                        planType = planType,
                        planName = result.accountPlanName ?: "API Verified Plan",
                        verificationSource = "${provider.displayName} API",
                        verificationStatus = EntitlementVerificationStatus.API_VERIFIED,
                        creditsRemainingUsd = result.creditsRemainingUsd,
                        createdAt = now,
                        updatedAt = now
                    )
                )
            } else {
                val first = existingEnts.first()
                entitlementDao.updateEntitlement(
                    first.copy(
                        planName = result.accountPlanName ?: first.planName,
                        creditsRemainingUsd = result.creditsRemainingUsd ?: first.creditsRemainingUsd,
                        updatedAt = now
                    )
                )
            }
        }

        providerDao.updateProvider(
            provider.copy(
                healthStatus = result.status,
                providerReportedQuota = result.quotaHeader ?: provider.providerReportedQuota,
                lastSuccessAt = if (result.credentialsAccepted) now else provider.lastSuccessAt,
                lastError = if (result.credentialsAccepted) null else safeMsg,
                accountPlanName = result.accountPlanName ?: provider.accountPlanName,
                accountCreditsRemainingUsd = result.creditsRemainingUsd ?: provider.accountCreditsRemainingUsd,
                catalogVersionTag = result.etag ?: result.lastModified ?: provider.catalogVersionTag,
                quotaResetAt = result.parsedQuota?.resetAtMillis ?: provider.quotaResetAt
            )
        )
        reclassifyProviderModels(providerId)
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
        modelDao.updateModel(freeModel.copy(lastTestStatus = result.status, lastVerifiedAt = now))
        reclassifyProviderModels(providerId)
        return result.copy(message = safeMsg)
    }

    suspend fun testSingleModel(
        providerId: String,
        model: AiModelEntity,
        allowBillableExecution: Boolean = false
    ): ModelCapabilityTestResult {
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return ModelCapabilityTestResult(
                healthResult = HealthCheckResult(ProviderHealthStatus.UNKNOWN_STATUS, "Encrypted storage unavailable.")
            )
        }
        val provider = providerDao.getProviderById(providerId)
            ?: return ModelCapabilityTestResult(HealthCheckResult(ProviderHealthStatus.UNKNOWN_STATUS, "Provider not found."))

        val keys = keyDao.getKeysForProvider(providerId)
        val targetKey = keys.firstOrNull { it.isEnabled && apiKeyManager.hasKey(it.id) }
            ?: return ModelCapabilityTestResult(HealthCheckResult(ProviderHealthStatus.NOT_CONNECTED, "No active API key found."))

        val secret = apiKeyManager.getSecretForTransport(targetKey.id)
            ?: return ModelCapabilityTestResult(HealthCheckResult(ProviderHealthStatus.INVALID_KEY, "Encrypted secret missing."))

        val ents = entitlementDao.getEntitlementsForProvider(providerId)
        val usages = quotaUsageDao.getQuotaUsageForProvider(providerId)
        val eval = ModelPolicyEngine.evaluateModel(provider, model, ents, usages, hasValidKey = true)

        val adapter = adapterRegistry.adapterFor(provider.apiFormat)
        val testRes = adapter.testModelExecution(
            provider = provider,
            apiKey = secret,
            model = model,
            policyEvaluation = eval,
            allowBillableExecution = allowBillableExecution,
            testJsonCapability = model.supportsJsonMode
        )
        val now = System.currentTimeMillis()
        val capSummary = buildString {
            append(if (testRes.basicTextSucceeded) "Text:OK" else "Text:FAIL")
            testRes.jsonModeSupported?.let { append(if (it) " · JSON:OK" else " · JSON:UNSUPPORTED") }
        }
        modelDao.updateModel(
            model.copy(
                supportsJsonMode = testRes.jsonModeSupported ?: model.supportsJsonMode,
                lastTestStatus = testRes.healthResult.status,
                lastVerifiedAt = now,
                capabilityTestSummary = capSummary,
                accountAccessStatus = if (testRes.basicTextSucceeded) "ACCESSIBLE" else model.accountAccessStatus
            )
        )
        reclassifyProviderModels(providerId)
        return testRes
    }

    /**
     * Controlled catalog refresh respecting interval caching; never resets usage counters.
     */
    suspend fun refreshCatalogIfDue(providerId: String, force: Boolean = false): Result<Int> {
        val provider = providerDao.getProviderById(providerId)
            ?: return Result.failure(IllegalArgumentException("Provider not found"))
        val now = System.currentTimeMillis()
        val nextDue = provider.nextScheduledRefreshAt ?: 0L
        if (!force && now < nextDue) {
            return Result.success(0)
        }
        return discoverModelsForProvider(providerId)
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
        val now = System.currentTimeMillis()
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
                                modelFamily = item.modelFamily,
                                contextWindow = item.contextWindow,
                                maxOutputTokens = item.maxOutputTokens,
                                inputPricePerMillionUsd = item.inputPricePerMillionUsd,
                                outputPricePerMillionUsd = item.outputPricePerMillionUsd,
                                freeTierEligible = item.isFreeTierEligible,
                                accountAccessStatus = item.accountAccessStatus,
                                supportedEndpoint = item.supportedEndpoint,
                                supportsJsonMode = item.supportsJsonMode,
                                supportsVision = item.supportsVision,
                                supportsTools = item.supportsTools,
                                supportsStreaming = item.supportsStreaming,
                                supportsAudio = item.supportsAudio,
                                supportsEmbeddings = item.supportsEmbeddings,
                                supportsReasoning = item.supportsReasoning,
                                isFreeVerified = item.isFreeVerified,
                                isEnabled = item.isFreeVerified || idx < 6,
                                isDefault = !hasDefault && item.isFreeVerified && idx == 0,
                                isDiscovered = true,
                                lastTestStatus = ProviderHealthStatus.CONNECTED,
                                lastVerifiedAt = now
                            )
                        )
                        addedCount++
                    } else {
                        // Update existing model metadata while preserving user's enabled/default/paid choices
                        modelDao.updateModel(
                            found.copy(
                                displayName = item.displayName.ifBlank { found.displayName },
                                modelFamily = item.modelFamily.ifBlank { found.modelFamily },
                                contextWindow = item.contextWindow ?: found.contextWindow,
                                maxOutputTokens = item.maxOutputTokens ?: found.maxOutputTokens,
                                inputPricePerMillionUsd = item.inputPricePerMillionUsd ?: found.inputPricePerMillionUsd,
                                outputPricePerMillionUsd = item.outputPricePerMillionUsd ?: found.outputPricePerMillionUsd,
                                freeTierEligible = item.isFreeTierEligible ?: found.freeTierEligible,
                                accountAccessStatus = item.accountAccessStatus,
                                supportedEndpoint = item.supportedEndpoint.ifBlank { found.supportedEndpoint },
                                supportsJsonMode = item.supportsJsonMode,
                                supportsVision = item.supportsVision || found.supportsVision,
                                supportsTools = item.supportsTools || found.supportsTools,
                                supportsStreaming = item.supportsStreaming || found.supportsStreaming,
                                supportsAudio = item.supportsAudio || found.supportsAudio,
                                supportsEmbeddings = item.supportsEmbeddings || found.supportsEmbeddings,
                                supportsReasoning = item.supportsReasoning || found.supportsReasoning,
                                isFreeVerified = item.isFreeVerified || found.isFreeVerified,
                                lastVerifiedAt = now
                            )
                        )
                    }
                }
                providerDao.updateProvider(
                    provider.copy(
                        healthStatus = ProviderHealthStatus.CONNECTED,
                        lastSuccessAt = now,
                        lastError = null,
                        lastCatalogRefreshAt = now,
                        catalogDataSource = "${provider.displayName} ${provider.modelsEndpoint}",
                        nextScheduledRefreshAt = now + CATALOG_REFRESH_INTERVAL_MS
                    )
                )
                reclassifyProviderModels(providerId)
                Result.success(addedCount)
            },
            onFailure = { ex ->
                val aiEx = ex as? AiProviderException
                val safeMsg = ApiKeyManager.redactSecrets(ex.message ?: "Model discovery failed.", secret)
                providerDao.updateProvider(
                    provider.copy(
                        healthStatus = aiEx?.healthStatus ?: ProviderHealthStatus.UNKNOWN_STATUS,
                        lastError = safeMsg,
                        lastCatalogFailedAt = now
                    )
                )
                reclassifyProviderModels(providerId)
                Result.failure(IllegalStateException(safeMsg))
            }
        )
    }

    suspend fun reclassifyProviderModels(providerId: String) {
        val provider = providerDao.getProviderById(providerId) ?: return
        val keys = keyDao.getKeysForProvider(providerId)
        val hasValidKey = apiKeyManager.isSecureStorageAvailable() &&
            keys.any { it.isEnabled && apiKeyManager.hasKey(it.id) }
        val ents = entitlementDao.getEntitlementsForProvider(providerId)
        val usages = quotaUsageDao.getQuotaUsageForProvider(providerId)
        val models = modelDao.getModelsForProvider(providerId)
        val now = System.currentTimeMillis()
        for (model in models) {
            val eval = ModelPolicyEngine.evaluateModel(provider, model, ents, usages, hasValidKey, now)
            if (model.availabilityStatus != eval.status || model.statusReason != eval.explanation) {
                modelDao.updateModel(
                    model.copy(
                        availabilityStatus = eval.status,
                        statusReason = eval.explanation
                    )
                )
            }
        }
    }

    suspend fun sendAiPrompt(
        prompt: String,
        taskType: AiTaskType,
        preferredProviderId: String? = null,
        preferredModelId: String? = null,
        allowBillableExecution: Boolean = false
    ): AiRoutingOutcome {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return AiRoutingOutcome.Failure("ai_empty_prompt", "Prompt cannot be empty.")
        }

        val providers = providerDao.getAllProvidersSnapshot()
        val allKeys = keyDao.getAllKeysSnapshot()
        val allModels = modelDao.getAllModelsSnapshot()
        val allEntitlements = entitlementDao.getAllEntitlementsSnapshot()
        val allUsages = quotaUsageDao.getAllQuotaUsageSnapshot()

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

        val now = System.currentTimeMillis()
        val outcome = routingEngine.routeAndExecute(
            providers = providers,
            keys = allKeys,
            models = allModels,
            request = AiRequest(
                prompt = cleanPrompt,
                history = recentHistory,
                taskType = taskType,
                allowBillableExecution = allowBillableExecution
            ),
            preferredProviderId = preferredProviderId,
            preferredModelId = preferredModelId,
            entitlements = allEntitlements,
            usageRecords = allUsages,
            nowMillis = now
        )

        when (outcome) {
            is AiRoutingOutcome.Success -> {
                outcome.failedAttempts.forEach { fail ->
                    providerDao.getProviderById(fail.providerId)?.let { p ->
                        providerDao.updateProvider(
                            p.copy(
                                healthStatus = fail.status,
                                providerReportedQuota = fail.quotaHeader ?: p.providerReportedQuota,
                                lastError = fail.reason,
                                quotaResetAt = fail.parsedQuota?.resetAtMillis ?: p.quotaResetAt
                            )
                        )
                        quotaManager.recordFailure(
                            provider = p,
                            keyId = fail.keyId,
                            modelId = fail.modelId,
                            taskType = taskType,
                            status = fail.status,
                            httpCode = fail.httpCode,
                            parsedQuota = fail.parsedQuota,
                            nowMillis = now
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
                            failureReason = fail.reason,
                            errorCategory = fail.errorCategory,
                            httpStatus = fail.httpCode,
                            safeErrorCode = fail.status.name,
                            recoveryAction = "Fallback to ${outcome.response.providerName}/${outcome.response.modelId}",
                            recoverySucceeded = true
                        )
                    )
                }

                // Update spend tracking if billable
                val updatedProvider = outcome.usedProvider.copy(
                    healthStatus = ProviderHealthStatus.CONNECTED,
                    requestCountEstimate = outcome.usedProvider.requestCountEstimate + 1,
                    totalTokensReported = outcome.usedProvider.totalTokensReported + (outcome.response.totalTokens ?: 0),
                    providerReportedQuota = outcome.response.providerQuotaHeader ?: outcome.usedProvider.providerReportedQuota,
                    lastSuccessAt = now,
                    lastError = null,
                    paidSpentUsd = outcome.usedProvider.paidSpentUsd + outcome.estimatedCostUsd,
                    quotaResetAt = outcome.response.parsedQuota?.resetAtMillis ?: outcome.usedProvider.quotaResetAt
                )
                providerDao.updateProvider(updatedProvider)

                keyDao.updateKey(
                    outcome.usedKey.copy(
                        healthStatus = ProviderHealthStatus.CONNECTED,
                        lastSuccessAt = now,
                        lastError = null
                    )
                )
                modelDao.updateModel(
                    outcome.usedModel.copy(
                        lastTestStatus = ProviderHealthStatus.CONNECTED,
                        paidSpentUsd = outcome.usedModel.paidSpentUsd + outcome.estimatedCostUsd,
                        lastVerifiedAt = now
                    )
                )
                quotaManager.recordSuccess(
                    provider = updatedProvider,
                    keyId = outcome.usedKey.id,
                    modelId = outcome.usedModel.modelId,
                    taskType = taskType,
                    response = outcome.response,
                    estimatedCostUsd = outcome.estimatedCostUsd,
                    nowMillis = now
                )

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
                        summary = "Succeeded [${outcome.policyStatus.name}] for ${taskType.name} via ${outcome.response.providerName} (${outcome.response.modelId})",
                        recoveryAction = if (outcome.failedAttempts.isNotEmpty()) "Recovered via smart fallback" else "Direct execution",
                        recoverySucceeded = true
                    )
                )
                reclassifyProviderModels(outcome.usedProvider.id)
            }
            is AiRoutingOutcome.Failure -> {
                outcome.failedAttempts.forEach { fail ->
                    providerDao.getProviderById(fail.providerId)?.let { p ->
                        providerDao.updateProvider(
                            p.copy(
                                healthStatus = fail.status,
                                providerReportedQuota = fail.quotaHeader ?: p.providerReportedQuota,
                                lastError = fail.reason,
                                quotaResetAt = fail.parsedQuota?.resetAtMillis ?: p.quotaResetAt
                            )
                        )
                        quotaManager.recordFailure(
                            provider = p,
                            keyId = fail.keyId,
                            modelId = fail.modelId,
                            taskType = taskType,
                            status = fail.status,
                            httpCode = fail.httpCode,
                            parsedQuota = fail.parsedQuota,
                            nowMillis = now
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
                            failureReason = fail.reason,
                            errorCategory = fail.errorCategory,
                            httpStatus = fail.httpCode,
                            safeErrorCode = fail.status.name,
                            recoveryAction = "Blocked or cooldown applied; zero unauthorized paid fallback",
                            recoverySucceeded = false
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

    companion object {
        const val CATALOG_REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours
    }
}
