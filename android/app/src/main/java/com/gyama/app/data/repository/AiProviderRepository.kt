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
import com.gyama.app.core.ai.DiscoveredModel
import com.gyama.app.core.ai.EntitlementPlanType
import com.gyama.app.core.ai.EntitlementVerificationStatus
import com.gyama.app.core.ai.FreeCostPolicyValidator
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.HealthCheckResult
import com.gyama.app.core.ai.ModelAvailabilityStatus
import com.gyama.app.core.ai.ModelCapabilityTestResult
import com.gyama.app.core.ai.ModelIntelligenceState
import com.gyama.app.core.ai.ModelPolicyEngine
import com.gyama.app.core.ai.ModelPolicyEvaluation
import com.gyama.app.core.ai.ModelRegistrationProfileCodec
import com.gyama.app.core.ai.OnboardingProgressState
import com.gyama.app.core.ai.OnboardingStage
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.transformLatest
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
            quotaSnapshot?.isExhausted == true && readyModelCount == 0 -> ProviderHealthStatus.QUOTA_EXHAUSTED
            readyModelCount > 0 &&
                (provider.healthStatus == ProviderHealthStatus.QUOTA_EXHAUSTED ||
                    provider.healthStatus == ProviderHealthStatus.RATE_LIMITED) -> ProviderHealthStatus.CONNECTED
            readyModelCount == 0 &&
                (rateLimitedModelCount > 0 || quotaSnapshot?.isRateLimited == true) &&
                quotaSnapshot?.isExhausted != true -> ProviderHealthStatus.RATE_LIMITED
            (provider.healthStatus == ProviderHealthStatus.QUOTA_EXHAUSTED ||
                provider.healthStatus == ProviderHealthStatus.RATE_LIMITED) &&
                quotaSnapshot?.isExhausted == false &&
                quotaSnapshot.isRateLimited == false &&
                rateLimitedModelCount == 0 -> ProviderHealthStatus.CONNECTED
            else -> provider.healthStatus
        }

    val enabledModelCount: Int
        get() = models.count { it.isEnabled }

    val verifiedFreeModelCount: Int
        get() = models.count {
            it.isEnabled && it.isChatCapable && (
                FreeCostPolicyValidator.evaluate(provider, it).eligibleForAutoRouting ||
                    modelEvaluations[it.modelId]?.status == ModelAvailabilityStatus.READY_FREE_QUOTA
                )
        }

    val readyModelCount: Int
        get() = models.count { m ->
            m.isEnabled && m.isChatCapable && modelEvaluations[m.modelId]?.let {
                it.status == ModelAvailabilityStatus.READY_FREE_QUOTA ||
                    it.status == ModelAvailabilityStatus.READY_SUBSCRIPTION ||
                    it.status == ModelAvailabilityStatus.READY_CREDITS ||
                    (it.status == ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED && it.eligibleForAutoRouting)
            } == true
        }

    val activeInferenceModelCount: Int
        get() = models.count { m ->
            m.isEnabled && m.isChatCapable &&
                modelEvaluations[m.modelId]?.intelligenceState == ModelIntelligenceState.ACTIVE
        }

    val checkingModelCount: Int
        get() = models.count { m ->
            val st = modelEvaluations[m.modelId]?.intelligenceState
            st == ModelIntelligenceState.CHECKING || st == ModelIntelligenceState.UNKNOWN_COST ||
                modelEvaluations[m.modelId]?.status == ModelAvailabilityStatus.UNKNOWN_CHECKING
        }

    val rateLimitedModelCount: Int
        get() = models.count { m ->
            modelEvaluations[m.modelId]?.intelligenceState == ModelIntelligenceState.RATE_LIMITED
        }

    val blockedOrUnavailableModelCount: Int
        get() = models.count { m ->
            val st = modelEvaluations[m.modelId]?.intelligenceState
            st == ModelIntelligenceState.BLOCKED ||
                st == ModelIntelligenceState.TEMPORARILY_UNAVAILABLE ||
                st == ModelIntelligenceState.INVALID_CREDENTIALS ||
                st == ModelIntelligenceState.UNSUPPORTED_CAPABILITY
        }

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

    val workingModels: List<AiModelEntity>
        get() = models.filter { m ->
            val eval = modelEvaluations[m.modelId]
            m.isEnabled && m.isChatCapable &&
                (eval?.intelligenceState == ModelIntelligenceState.ACTIVE || eval?.ownerAcceptedBy != null)
        }.sortedWith(
            compareByDescending<AiModelEntity> { it.isDefault }
                .thenByDescending { ModelRegistrationProfileCodec.isOwnerAccepted(it.capabilityTestSummary) }
                .thenBy { it.avgLatencyMs ?: Long.MAX_VALUE }
                .thenBy { it.displayName }
        )

    val uncheckedFreeModels: List<AiModelEntity>
        get() = models.filter { m ->
            val eval = modelEvaluations[m.modelId]
            m.isEnabled && m.isChatCapable &&
                eval != null &&
                eval.intelligenceState == ModelIntelligenceState.CHECKING &&
                (eval.status == ModelAvailabilityStatus.READY_FREE_QUOTA ||
                    eval.status == ModelAvailabilityStatus.READY_SUBSCRIPTION ||
                    eval.status == ModelAvailabilityStatus.READY_CREDITS)
        }.sortedWith(
            compareByDescending<AiModelEntity> { it.isDefault }
                .thenByDescending { it.isFreeVerified }
                .thenBy { it.displayName }
        )

    val rejectedModels: List<AiModelEntity>
        get() {
            val workingIds = workingModels.map { it.modelId }.toSet()
            val uncheckedIds = uncheckedFreeModels.map { it.modelId }.toSet()
            return models.filter { it.modelId !in workingIds && it.modelId !in uncheckedIds }
        }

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
    val identificationReason: String,
    val passedModelsCount: Int = 0,
    val failedModelsCount: Int = 0,
    val remainingUncheckedFreeCount: Int = 0
)

data class BatchVerificationSummary(
    val providerId: String,
    val providerName: String,
    val totalChecked: Int,
    val passedCount: Int,
    val failedCount: Int,
    val remainingUncheckedFree: Int,
    val errorBreakdown: Map<String, Int> = emptyMap(),
    val lastHealthCheck: HealthCheckResult? = null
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

    private data class ProviderBundleDbSnapshot(
        val providers: List<AiProviderEntity>,
        val keys: List<AiApiKeyEntity>,
        val models: List<AiModelEntity>,
        val entitlements: List<AiEntitlementEntity>,
        val usages: List<AiQuotaUsageEntity>
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeProviderBundles(): Flow<List<AiProviderBundle>> = combine(
        providerDao.observeAllProviders(),
        keyDao.observeAllKeys(),
        modelDao.observeAllModels(),
        entitlementDao.observeAllEntitlements(),
        quotaUsageDao.observeAllQuotaUsage()
    ) { providers, keys, models, entitlements, usages ->
        ProviderBundleDbSnapshot(
            providers = providers,
            keys = keys,
            models = models,
            entitlements = entitlements,
            usages = usages
        )
    }.transformLatest { snapshot ->
        val providers = snapshot.providers
        val keys = snapshot.keys
        val models = snapshot.models
        val entitlements = snapshot.entitlements
        val usages = snapshot.usages

        fun buildBundles(now: Long): List<AiProviderBundle> {
            val storageOk = apiKeyManager.isSecureStorageAvailable()
            val keysByProvider = keys.groupBy { it.providerId }
            val modelsByProvider = models.groupBy { it.providerId }
            val entByProvider = entitlements.groupBy { it.providerId }
            val usageByProvider = usages.groupBy { it.providerId }

            return providers.map { provider ->
                val pKeys = keysByProvider[provider.id].orEmpty()
                val verifiedKeyIds = if (storageOk) {
                    pKeys.filter { apiKeyManager.hasKey(it.id) }.map { it.id }.toSet()
                } else {
                    emptySet()
                }
                val activeKeyExists = pKeys.any { it.isEnabled && it.id in verifiedKeyIds }
                val pModels = modelsByProvider[provider.id].orEmpty().filter { m ->
                    m.isDiscovered || m.accountAccessStatus.equals("MANUAL", ignoreCase = true)
                }
                val pEnts = entByProvider[provider.id].orEmpty()
                val pUsage = usageByProvider[provider.id].orEmpty()

                val snap = quotaManager.buildQuotaSnapshot(provider, pUsage, now)
                val recoveredInMemory = (provider.healthStatus == ProviderHealthStatus.QUOTA_EXHAUSTED ||
                    provider.healthStatus == ProviderHealthStatus.RATE_LIMITED) &&
                    activeKeyExists &&
                    !snap.isExhausted &&
                    !snap.isRateLimited

                val effectiveProvider = when {
                    !activeKeyExists && provider.healthStatus == ProviderHealthStatus.CONNECTED ->
                        provider.copy(healthStatus = ProviderHealthStatus.NOT_CONNECTED)
                    recoveredInMemory ->
                        provider.copy(
                            healthStatus = ProviderHealthStatus.CONNECTED,
                            lastError = null,
                            quotaResetAt = provider.quotaResetAt?.takeIf { it > now }
                        )
                    else -> provider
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

        val initialNow = System.currentTimeMillis()
        emit(buildBundles(initialNow))

        // Automatically re-evaluate once upcoming short rate-limit cooldowns or quota resets expire so UI & Resume unlock cleanly
        fun nextUpcomingExpiry(nowTs: Long): Long? = buildList {
            usages.mapNotNull { it.cooldownUntilMillis }.filter { it > nowTs }.forEach { add(it) }
            providers.mapNotNull { it.quotaResetAt }.filter { it > nowTs }.forEach { add(it) }
        }.minOrNull()

        var nextExpiry = nextUpcomingExpiry(initialNow)
        while (nextExpiry != null) {
            val currentNow = System.currentTimeMillis()
            val waitMs = (nextExpiry - currentNow + 250L).coerceIn(250L, 120_000L)
            delay(waitMs)
            val refreshedNow = System.currentTimeMillis()
            emit(buildBundles(refreshedNow))
            nextExpiry = nextUpcomingExpiry(refreshedNow)
        }
    }

    fun observeChatMessages(): Flow<List<AiChatMessageEntity>> = chatDao.observeMessages()

    fun observeOperationalKnowledge(): Flow<List<OperationalKnowledgeEntity>> = knowledgeDao.observeKnowledge()

    suspend fun seedBuiltInCatalogIfNeeded() {
        for (spec in BuiltInProviderCatalog.builtInProviders) {
            // Seed provider metadata only — NEVER seed preloaded/sample AI models.
            providerDao.insertIfAbsent(spec.provider)
        }
        // Clean unused legacy preseeded built-in models safely without touching keys, usage, chat, or knowledge history.
        modelDao.purgeUnusedSeededBuiltInModels()
        val allModels = modelDao.getAllModelsSnapshot()
        for (model in allModels) {
            if (!model.isDiscovered && !model.accountAccessStatus.equals("MANUAL", ignoreCase = true)) {
                val p = providerDao.getProviderById(model.providerId)
                if (p?.isBuiltIn == true && (model.isEnabled || model.isDefault || model.lastSuccessfulInferenceAt != null)) {
                    modelDao.updateModel(
                        model.copy(
                            isEnabled = false,
                            isDefault = false,
                            lastSuccessfulInferenceAt = null,
                            accountAccessStatus = "SEEDED_REMOVED",
                            lastTestStatus = ProviderHealthStatus.NOT_CONNECTED,
                            statusReason = "Preseeded model removed; add an API key to discover live models."
                        )
                    )
                }
            }
        }
        reconcileAllProviderHealthStates()
    }

    /**
     * Ensures persisted provider health statuses and stale cached model availability never stay active
     * when keys are missing, deleted, disabled, or encrypted storage lost secrets on restore.
     */
    suspend fun reconcileAllProviderHealthStates(nowMillis: Long = System.currentTimeMillis()) {
        val storageOk = apiKeyManager.isSecureStorageAvailable()
        val providers = providerDao.getAllProvidersSnapshot()
        for (provider in providers) {
            reconcileProviderHealthState(provider, storageOk, nowMillis)
        }
    }

    private suspend fun reconcileProviderHealthState(
        provider: AiProviderEntity,
        storageOk: Boolean = apiKeyManager.isSecureStorageAvailable(),
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val keys = keyDao.getKeysForProvider(provider.id)
        val activeValidKeyIds = if (storageOk) {
            keys.filter { it.isEnabled && apiKeyManager.hasKey(it.id) }.map { it.id }.toSet()
        } else {
            emptySet()
        }
        val hasActiveSecret = activeValidKeyIds.isNotEmpty()
        var currentProvider = provider
        if (!hasActiveSecret && provider.healthStatus != ProviderHealthStatus.NOT_CONNECTED) {
            currentProvider = provider.copy(
                healthStatus = ProviderHealthStatus.NOT_CONNECTED,
                lastError = if (keys.isNotEmpty() && !storageOk) "Encrypted key storage unavailable." else null
            )
            providerDao.updateProvider(currentProvider)
        } else if (hasActiveSecret) {
            val usages = quotaUsageDao.getQuotaUsageForProvider(provider.id)
            val monthly = quotaManager.monthlyUsageTotals(provider.id, usages, nowMillis)
            val monthlyExhausted = (provider.monthlyRequestLimit != null && monthly.requestCount >= provider.monthlyRequestLimit) ||
                (provider.monthlyTokenLimit != null && monthly.totalTokens >= provider.monthlyTokenLimit)
            val accountUsages = usages.filter { it.modelId.isBlank() }
            val activeAccountCooldown = accountUsages.mapNotNull { it.cooldownUntilMillis }.maxOrNull() ?: 0L
            val hasTrackedReset = provider.quotaResetAt != null || accountUsages.any {
                it.cooldownUntilMillis != null ||
                    it.lastErrorCode?.contains("QUOTA_EXHAUSTED") == true ||
                    it.lastErrorCode?.contains("RATE_LIMITED") == true ||
                    it.lastErrorCode?.contains("429") == true
            }
            val effectiveResetAt = maxOf(activeAccountCooldown, provider.quotaResetAt ?: 0L)
            val recoveredHealth = (provider.healthStatus == ProviderHealthStatus.QUOTA_EXHAUSTED ||
                provider.healthStatus == ProviderHealthStatus.RATE_LIMITED) &&
                !monthlyExhausted &&
                hasTrackedReset &&
                effectiveResetAt <= nowMillis

            val effectiveSpent = ModelPolicyEngine.effectiveProviderPaidSpent(provider, nowMillis)
            val spendRolledOver = provider.paidSpentUsd > 0.0 && effectiveSpent == 0.0

            if (recoveredHealth || spendRolledOver) {
                currentProvider = provider.copy(
                    healthStatus = if (recoveredHealth) ProviderHealthStatus.CONNECTED else provider.healthStatus,
                    lastError = if (recoveredHealth) null else provider.lastError,
                    quotaResetAt = if (recoveredHealth || (provider.quotaResetAt != null && provider.quotaResetAt <= nowMillis)) null else provider.quotaResetAt,
                    paidSpentUsd = effectiveSpent
                )
                providerDao.updateProvider(currentProvider)
            }
        }

        val usages = if (hasActiveSecret) quotaUsageDao.getQuotaUsageForProvider(provider.id) else emptyList()
        val accountCooldown = usages.filter { it.modelId.isBlank() }.mapNotNull { it.cooldownUntilMillis }.maxOrNull() ?: 0L

        // Never treat previously discovered models as currently available when active secrets are missing or key bindings no longer match
        val models = modelDao.getModelsForProvider(provider.id)
        for (model in models) {
            if (model.accountAccessStatus.equals("MANUAL", ignoreCase = true)) {
                if (!hasActiveSecret && model.lastSuccessfulInferenceAt != null) {
                    modelDao.updateModel(
                        model.copy(
                            lastSuccessfulInferenceAt = null,
                            lastTestStatus = ProviderHealthStatus.NOT_CONNECTED,
                            statusReason = "API key missing or disabled; revalidate key before use."
                        )
                    )
                }
                continue
            }
            val boundKeys = ModelRegistrationProfileCodec.discoveredKeyIds(model.capabilityTestSummary)
            val coveredByActiveKey = hasActiveSecret && (boundKeys.isEmpty() || boundKeys.any { it in activeValidKeyIds })
            if (!coveredByActiveKey && (model.isEnabled || model.lastSuccessfulInferenceAt != null ||
                    model.accountAccessStatus.equals("ACCESSIBLE", ignoreCase = true) ||
                    model.accountAccessStatus.equals("DISCOVERED", ignoreCase = true))
            ) {
                modelDao.updateModel(
                    model.copy(
                        isEnabled = false,
                        lastSuccessfulInferenceAt = null,
                        lastTestStatus = ProviderHealthStatus.NOT_CONNECTED,
                        accountAccessStatus = "NEEDS_REVALIDATION",
                        statusReason = if (!hasActiveSecret) {
                            "Active API key missing or disabled; re-add key and rediscover models."
                        } else {
                            "Discovered under a different API key; rediscover with current active key."
                        }
                    )
                )
            } else if (coveredByActiveKey) {
                val modelSpent = ModelPolicyEngine.effectiveModelPaidSpent(currentProvider, model, nowMillis)
                val modelSpendRolled = model.paidSpentUsd > 0.0 && modelSpent == 0.0
                val isModelQuotaOrRate = model.lastTestStatus == ProviderHealthStatus.QUOTA_EXHAUSTED ||
                    model.lastTestStatus == ProviderHealthStatus.RATE_LIMITED
                val modelCooldown = usages.filter { it.modelId == model.modelId }.mapNotNull { it.cooldownUntilMillis }.maxOrNull() ?: 0L
                val modelTracked = modelCooldown > 0L || provider.quotaResetAt != null ||
                    usages.any { (it.modelId == model.modelId || it.modelId.isBlank()) && (it.cooldownUntilMillis != null || it.lastErrorCode != null) }
                val effectiveModelReset = maxOf(modelCooldown, accountCooldown, provider.quotaResetAt ?: 0L)
                val modelRecovered = isModelQuotaOrRate && modelTracked && effectiveModelReset <= nowMillis
                if (modelRecovered || modelSpendRolled) {
                    modelDao.updateModel(
                        model.copy(
                            lastTestStatus = if (modelRecovered) {
                                if (model.lastSuccessfulInferenceAt != null) ProviderHealthStatus.CONNECTED else ProviderHealthStatus.NOT_CONNECTED
                            } else {
                                model.lastTestStatus
                            },
                            lastErrorCategory = if (modelRecovered) "" else model.lastErrorCategory,
                            statusReason = if (modelRecovered) "Quota/rate-limit window reset." else model.statusReason,
                            paidSpentUsd = modelSpent
                        )
                    )
                }
            }
        }
    }

    /**
     * Universal One-Key Onboarding:
     * Identifies provider from API key pattern, saves encrypted key, runs non-billable connection test,
     * discovers models automatically, and probes up to [maxFreeProbeCount] top verified-free chat models
     * with a compact structured registration prompt so working (PASS) models are registered cleanly
     * and failing models are separated by exact error category.
     */
    suspend fun submitUniversalApiKey(
        rawSecret: String,
        nickname: String = "",
        explicitProviderId: String? = null,
        maxFreeProbeCount: Int = 1,
        onProgress: (OnboardingProgressState) -> Unit = {}
    ): Result<UniversalKeyOnboardingResult> {
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return Result.failure(IllegalStateException("err_secure_storage_unavailable"))
        }
        val cleanSecret = rawSecret.trim()
        if (cleanSecret.length < 8) {
            return Result.failure(IllegalArgumentException("err_api_key_invalid"))
        }

        onProgress(
            OnboardingProgressState(
                stage = OnboardingStage.VALIDATING_KEY,
                statusNote = "Detecting provider & validating API key..."
            )
        )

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
            onProgress(OnboardingProgressState(stage = OnboardingStage.FAILED, statusNote = "Could not identify AI provider."))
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

        onProgress(
            OnboardingProgressState(
                stage = OnboardingStage.VALIDATING_KEY,
                providerName = provider.displayName,
                statusNote = "Saving encrypted key & testing ${provider.displayName}..."
            )
        )

        val keyLabel = nickname.trim().ifEmpty { "${provider.displayName} Key" }
        val keyEntity = addApiKey(provider.id, keyLabel, cleanSecret, autoVerify = false)
            .getOrElse { return Result.failure(it) }

        var healthCheck = preflightHealth ?: testProviderConnection(provider.id, keyEntity.id)
        var discoveredCount = 0
        var discoverySucceeded = false
        if ((healthCheck.credentialsAccepted || healthCheck.status == ProviderHealthStatus.CONNECTED) &&
            provider.supportsModelDiscovery
        ) {
            onProgress(
                OnboardingProgressState(
                    stage = OnboardingStage.DISCOVERING_MODELS,
                    providerName = provider.displayName,
                    statusNote = "Fetching live /models catalog from ${provider.displayName}..."
                )
            )
            val discoveryRes = discoverModelsForProvider(provider.id, specificKeyId = keyEntity.id)
            if (discoveryRes.isSuccess) {
                discoveredCount = discoveryRes.getOrDefault(0)
                discoverySucceeded = true
            } else {
                val errMsg = discoveryRes.exceptionOrNull()?.message ?: "Model discovery failed."
                healthCheck = healthCheck.copy(
                    modelDiscoverySucceeded = false,
                    message = errMsg
                )
            }
        } else {
            reclassifyProviderModels(provider.id)
        }

        var passedCount = 0
        var failedCount = 0
        var remainingUnchecked = 0

        // Controlled zero-cost live inference probe batch on top verified-free chat models
        if ((healthCheck.credentialsAccepted || healthCheck.status == ProviderHealthStatus.CONNECTED) &&
            (!provider.supportsModelDiscovery || discoverySucceeded)
        ) {
            val latestProvider = providerDao.getProviderById(provider.id) ?: provider
            if (latestProvider.freeTierStatus == FreeTierStatus.FREE_VERIFIED ||
                latestProvider.freeTierStatus == FreeTierStatus.FREE_LIMITED
            ) {
                val batch = verifyFreeModelsBatch(
                    providerId = latestProvider.id,
                    maxCount = maxFreeProbeCount.coerceAtLeast(1),
                    includeAlreadyChecked = false,
                    specificKeyId = keyEntity.id,
                    onProgress = onProgress
                )
                passedCount = batch.passedCount
                failedCount = batch.failedCount
                remainingUnchecked = batch.remainingUncheckedFree

                val probe = batch.lastHealthCheck
                if (probe != null) {
                    healthCheck = if (passedCount > 0) {
                        probe.copy(
                            status = ProviderHealthStatus.CONNECTED,
                            credentialsAccepted = true,
                            modelDiscoverySucceeded = healthCheck.modelDiscoverySucceeded,
                            inferenceSucceeded = true,
                            message = "$passedCount working free model(s) verified, $failedCount separated by error."
                        )
                    } else {
                        probe.copy(
                            status = if (probe.status == ProviderHealthStatus.INVALID_KEY) ProviderHealthStatus.INVALID_KEY else ProviderHealthStatus.CONNECTED,
                            credentialsAccepted = probe.status != ProviderHealthStatus.INVALID_KEY,
                            modelDiscoverySucceeded = healthCheck.modelDiscoverySucceeded,
                            message = "/models reachable (HTTP ${healthCheck.httpCode ?: 200}); free model probe: ${probe.message}"
                        )
                    }
                }
            }
        }

        onProgress(
            OnboardingProgressState(
                stage = if (healthCheck.credentialsAccepted || healthCheck.status == ProviderHealthStatus.CONNECTED) {
                    OnboardingStage.COMPLETED
                } else {
                    OnboardingStage.FAILED
                },
                providerName = provider.displayName,
                totalCandidates = passedCount + failedCount,
                checkedCount = passedCount + failedCount,
                passedCount = passedCount,
                failedCount = failedCount,
                statusNote = healthCheck.message
            )
        )

        return Result.success(
            UniversalKeyOnboardingResult(
                providerId = provider.id,
                providerName = provider.displayName,
                keyEntity = keyDao.getKeyById(keyEntity.id) ?: keyEntity,
                healthCheck = healthCheck,
                discoveredModelsCount = discoveredCount,
                identificationReason = chosenCandidate.reason,
                passedModelsCount = passedCount,
                failedModelsCount = failedCount,
                remainingUncheckedFreeCount = remainingUnchecked
            )
        )
    }

    /**
     * Bounded zero-cost verification batch over top eligible free-tier chat models.
     * Never probes paid or unknown-cost models. Separates PASS models (ACTIVE + registration profile)
     * from FAIL models (disabled/marked by exact error category) and promotes a verified PASS model as default.
     */
    suspend fun verifyFreeModelsBatch(
        providerId: String,
        maxCount: Int = DEFAULT_ONBOARDING_BATCH_PROBE_LIMIT,
        includeAlreadyChecked: Boolean = false,
        specificKeyId: String? = null,
        onProgress: (OnboardingProgressState) -> Unit = {}
    ): BatchVerificationSummary {
        val provider = providerDao.getProviderById(providerId)
            ?: return BatchVerificationSummary(providerId, providerId, 0, 0, 0, 0)
        if (provider.freeTierStatus != FreeTierStatus.FREE_VERIFIED &&
            provider.freeTierStatus != FreeTierStatus.FREE_LIMITED
        ) {
            return BatchVerificationSummary(providerId, provider.displayName, 0, 0, 0, 0)
        }

        val ents = entitlementDao.getEntitlementsForProvider(providerId)
        val usages = quotaUsageDao.getQuotaUsageForProvider(providerId)
        val now = System.currentTimeMillis()
        val allEligible = modelDao.getModelsForProvider(providerId)
            .filter {
                it.isEnabled &&
                    it.isChatCapable &&
                    (it.isDiscovered || it.accountAccessStatus.equals("MANUAL", ignoreCase = true)) &&
                    (specificKeyId == null ||
                        ModelRegistrationProfileCodec.discoveredKeyIds(it.capabilityTestSummary).let { d -> d.isEmpty() || specificKeyId in d })
            }
            .filter { m ->
                val eval = ModelPolicyEngine.evaluateModel(provider, m, ents, usages, hasValidKey = true, nowMillis = now)
                !eval.isBillable &&
                    eval.eligibleForAutoRouting &&
                    eval.status == ModelAvailabilityStatus.READY_FREE_QUOTA &&
                    quotaManager.canFinishWithinQuota(provider, m, usages, 64, now)
            }
            .filter { m ->
                if (includeAlreadyChecked) {
                    true
                } else {
                    val lastProbe = m.lastSuccessfulInferenceAt
                    lastProbe == null || (now - lastProbe >= ONBOARDING_PROBE_COOLDOWN_MS)
                }
            }
            .sortedWith(
                compareByDescending<AiModelEntity> { it.isDefault }
                    .thenByDescending { it.isFreeVerified }
                    .thenByDescending { priorityModelBoost(it.modelId) }
                    .thenBy { it.displayName }
            )

        val candidates = allEligible.take(maxCount.coerceAtLeast(1))
        if (candidates.isEmpty()) {
            return BatchVerificationSummary(providerId, provider.displayName, 0, 0, 0, 0)
        }

        var passed = 0
        var failed = 0
        var checked = 0
        var lastCheck: HealthCheckResult? = null
        val errorCounts = linkedMapOf<String, Int>()

        for (candidate in candidates) {
            onProgress(
                OnboardingProgressState(
                    stage = OnboardingStage.PROBING_FREE_MODELS,
                    providerName = provider.displayName,
                    totalCandidates = candidates.size,
                    checkedCount = checked,
                    passedCount = passed,
                    failedCount = failed,
                    currentModelId = candidate.modelId,
                    statusNote = "Testing ${checked + 1}/${candidates.size}: ${candidate.modelId}"
                )
            )
            val latestProvider = providerDao.getProviderById(providerId) ?: provider
            val probe = runFreeInferenceProbe(latestProvider, candidate, specificKeyId = specificKeyId)
            lastCheck = probe
            checked++
            if (probe.inferenceSucceeded) {
                passed++
            } else {
                failed++
                val errCat = AdapterCommon.classifyErrorCategory(probe.status, probe.httpCode, probe.message)
                errorCounts[errCat] = (errorCounts[errCat] ?: 0) + 1
                // Stop batch early only for true account-wide blocks
                if (probe.status == ProviderHealthStatus.INVALID_KEY ||
                    probe.status == ProviderHealthStatus.QUOTA_EXHAUSTED
                ) {
                    break
                }
            }
        }

        onProgress(
            OnboardingProgressState(
                stage = OnboardingStage.SORTING_RESULTS,
                providerName = provider.displayName,
                totalCandidates = candidates.size,
                checkedCount = checked,
                passedCount = passed,
                failedCount = failed,
                statusNote = "Organizing $passed working & $failed rejected model(s)..."
            )
        )

        // Ensure a verified PASS model is set as provider default if current default failed or isn't verified
        val updatedModels = modelDao.getModelsForProvider(providerId)
        val passModels = updatedModels.filter {
            it.isEnabled && it.isChatCapable && it.lastSuccessfulInferenceAt != null &&
                it.lastTestStatus == ProviderHealthStatus.CONNECTED
        }
        val currentDefaultPasses = passModels.any { it.isDefault }
        if (passModels.isNotEmpty() && !currentDefaultPasses) {
            val bestPass = passModels.sortedWith(
                compareByDescending<AiModelEntity> { it.isFreeVerified }
                    .thenBy { it.avgLatencyMs ?: Long.MAX_VALUE }
                    .thenBy { it.displayName }
            ).first()
            setDefaultModel(bestPass)
        }

        val postEnts = entitlementDao.getEntitlementsForProvider(providerId)
        val postUsages = quotaUsageDao.getQuotaUsageForProvider(providerId)
        val postNow = System.currentTimeMillis()
        val postProvider = providerDao.getProviderById(providerId) ?: provider
        val remainingUnchecked = modelDao.getModelsForProvider(providerId).count { m ->
            m.isEnabled && m.isChatCapable && m.lastSuccessfulInferenceAt == null &&
                ModelPolicyEngine.evaluateModel(postProvider, m, postEnts, postUsages, hasValidKey = true, nowMillis = postNow)
                    .let { it.status == ModelAvailabilityStatus.READY_FREE_QUOTA && it.intelligenceState == ModelIntelligenceState.CHECKING }
        }

        return BatchVerificationSummary(
            providerId = providerId,
            providerName = postProvider.displayName,
            totalChecked = checked,
            passedCount = passed,
            failedCount = failed,
            remainingUncheckedFree = remainingUnchecked,
            errorBreakdown = errorCounts,
            lastHealthCheck = lastCheck
        )
    }

    private fun priorityModelBoost(modelId: String): Int {
        val id = modelId.lowercase()
        return when {
            id.contains("gpt-oss-120b") -> 10
            id.contains("gemini-2.5-flash") && !id.contains("lite") -> 9
            id.contains("llama-3.3-70b") -> 8
            id.contains("gemini-2.5-flash-lite") -> 7
            id.contains("gemini-2.0-flash") -> 6
            id.contains("qwen") -> 5
            id.contains("llama-3.1-8b") -> 4
            id.contains("gemma") -> 3
            else -> 0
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
                freeTierEligible = null,
                accountAccessStatus = "MANUAL",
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

    /**
     * Explicitly accepts a chat model on behalf of the Founder / Owner ("Kalpesh (Owner)") so it runs cleanly
     * without being placed into Rejected, even if previously failed/unverified/billable.
     */
    suspend fun acceptModelByOwner(
        providerId: String,
        model: AiModelEntity,
        ownerName: String = ModelRegistrationProfileCodec.DEFAULT_OWNER_NAME
    ) {
        if (!model.isChatCapable) return
        val now = System.currentTimeMillis()
        providerDao.getProviderById(providerId)?.let { p ->
            if (!p.isEnabled || p.isManuallyPaused) {
                providerDao.updateProvider(p.copy(isEnabled = true, isManuallyPaused = false))
            }
        }
        val cleanOwner = ownerName.trim().ifBlank { ModelRegistrationProfileCodec.DEFAULT_OWNER_NAME }
        val updatedSummary = ModelRegistrationProfileCodec.withOwnerAcceptance(
            existingSummary = model.capabilityTestSummary,
            accepted = true,
            ownerName = cleanOwner
        )
        modelDao.updateModel(
            model.copy(
                isEnabled = true,
                retryEligible = true,
                lastTestStatus = ProviderHealthStatus.CONNECTED,
                lastCheckedAt = now,
                lastErrorCategory = "",
                accountAccessStatus = "OWNER_ACCEPTED",
                statusReason = "Accepted by $cleanOwner — authorized to run.",
                capabilityTestSummary = updatedSummary
            )
        )
        // Clear any lingering cooldown on this specific model so the owner can run it immediately
        val usages = quotaUsageDao.getQuotaUsageForProvider(providerId)
        usages.filter { it.modelId == model.modelId && (it.cooldownUntilMillis != null || it.lastErrorCode != null) }
            .forEach { usage ->
                quotaUsageDao.upsertUsage(
                    usage.copy(
                        cooldownUntilMillis = null,
                        lastErrorCode = null,
                        updatedAt = now
                    )
                )
            }
        knowledgeDao.insert(
            OperationalKnowledgeEntity(
                providerId = providerId,
                providerName = providerDao.getProviderById(providerId)?.displayName ?: providerId,
                modelId = model.modelId,
                taskType = AiTaskType.GENERAL_CHAT,
                succeeded = true,
                isUserVerified = true,
                summary = "Accepted by $cleanOwner to run ${model.modelId}",
                recoveryAction = "Owner override applied; removed from Rejected list",
                recoverySucceeded = true
            )
        )
        reclassifyProviderModels(providerId)
    }

    suspend fun revokeOwnerModelAcceptance(model: AiModelEntity) {
        val stripped = ModelRegistrationProfileCodec.withOwnerAcceptance(
            existingSummary = model.capabilityTestSummary,
            accepted = false
        )
        modelDao.updateModel(
            model.copy(
                accountAccessStatus = if (model.isDiscovered) "UNKNOWN" else "MANUAL",
                capabilityTestSummary = stripped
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
        invalidateModelsForKeyChange(key.providerId, key.id, removeKeyBinding = true)
        providerDao.getProviderById(key.providerId)?.let { p ->
            providerDao.updateProvider(p.copy(healthStatus = ProviderHealthStatus.NOT_CONNECTED, lastError = null))
            reconcileProviderHealthState(p)
        }
        return Result.success(updated)
    }

    suspend fun toggleApiKeyEnabled(key: AiApiKeyEntity, enabled: Boolean) {
        keyDao.updateKey(key.copy(isEnabled = enabled))
        if (!enabled) {
            invalidateModelsForKeyChange(key.providerId, key.id, removeKeyBinding = false)
        }
        providerDao.getProviderById(key.providerId)?.let { reconcileProviderHealthState(it) }
    }

    suspend fun deleteApiKey(key: AiApiKeyEntity) {
        apiKeyManager.deleteKey(key.id)
        keyDao.deleteKey(key)
        invalidateModelsForKeyChange(key.providerId, key.id, removeKeyBinding = true)
        providerDao.getProviderById(key.providerId)?.let { reconcileProviderHealthState(it) }
    }

    private suspend fun invalidateModelsForKeyChange(
        providerId: String,
        changedKeyId: String,
        removeKeyBinding: Boolean
    ) {
        val activeKeysAfter = keyDao.getKeysForProvider(providerId)
            .filter { it.isEnabled && apiKeyManager.hasKey(it.id) }
            .map { it.id }
            .toSet()
        val models = modelDao.getModelsForProvider(providerId)
        for (model in models) {
            if (model.accountAccessStatus.equals("MANUAL", ignoreCase = true)) {
                if (activeKeysAfter.isEmpty()) {
                    modelDao.updateModel(
                        model.copy(
                            lastSuccessfulInferenceAt = null,
                            lastTestStatus = ProviderHealthStatus.NOT_CONNECTED
                        )
                    )
                }
                continue
            }
            val prevKeys = ModelRegistrationProfileCodec.discoveredKeyIds(model.capabilityTestSummary)
            val verifiedKey = ModelRegistrationProfileCodec.verifiedKeyId(model.capabilityTestSummary)
            if (prevKeys.isNotEmpty() && changedKeyId !in prevKeys && verifiedKey != changedKeyId) {
                continue
            }
            val (nextSummary, remainingKeys) = if (removeKeyBinding) {
                ModelRegistrationProfileCodec.withoutKeyContext(model.capabilityTestSummary, changedKeyId)
            } else {
                model.capabilityTestSummary to prevKeys
            }
            val stillHasActiveOwner = remainingKeys.any { it != changedKeyId && it in activeKeysAfter }
            if (!stillHasActiveOwner) {
                modelDao.updateModel(
                    model.copy(
                        isEnabled = false,
                        isDefault = false,
                        lastSuccessfulInferenceAt = null,
                        lastTestStatus = ProviderHealthStatus.NOT_CONNECTED,
                        accountAccessStatus = "NEEDS_REVALIDATION",
                        statusReason = "API key changed or disabled; re-discover and verify models.",
                        capabilityTestSummary = nextSummary
                    )
                )
            } else if (removeKeyBinding) {
                modelDao.updateModel(
                    model.copy(
                        lastSuccessfulInferenceAt = if (verifiedKey == changedKeyId) null else model.lastSuccessfulInferenceAt,
                        capabilityTestSummary = nextSummary
                    )
                )
            }
        }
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
                    accountAccessStatus = if (existing.isDiscovered) existing.accountAccessStatus else "MANUAL",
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
                accountAccessStatus = "MANUAL",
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

        val ents = entitlementDao.getEntitlementsForProvider(providerId)
        val usages = quotaUsageDao.getQuotaUsageForProvider(providerId)
        val now = System.currentTimeMillis()
        val models = modelDao.getModelsForProvider(providerId)
        val freeModels = models.filter { m ->
            if (!m.isEnabled || !m.isChatCapable) return@filter false
            val eval = ModelPolicyEngine.evaluateModel(provider, m, ents, usages, hasValidKey = true, nowMillis = now)
            !eval.isBillable && (
                eval.status == ModelAvailabilityStatus.READY_FREE_QUOTA ||
                    FreeCostPolicyValidator.evaluate(provider, m).eligibleForAutoRouting
                )
        }
        val freeModel = freeModels.firstOrNull { it.isDefault } ?: freeModels.firstOrNull()
            ?: return HealthCheckResult(
                status = ProviderHealthStatus.MODEL_UNAVAILABLE,
                message = "No verified-free model is enabled for ${provider.displayName}. Unknown-cost or paid inference tests are blocked.",
                stage = ConnectionCheckStage.FAILED,
                configValid = true
            )

        return runFreeInferenceProbe(provider, freeModel)
    }

    private suspend fun runFreeInferenceProbe(
        provider: AiProviderEntity,
        freeModel: AiModelEntity,
        specificKeyId: String? = null
    ): HealthCheckResult {
        val keys = keyDao.getKeysForProvider(provider.id)
        val boundKeyIds = ModelRegistrationProfileCodec.discoveredKeyIds(freeModel.capabilityTestSummary)
        val targetKey = (if (specificKeyId != null) {
            keys.firstOrNull { it.id == specificKeyId && it.isEnabled && apiKeyManager.hasKey(it.id) }
        } else null) ?: keys.firstOrNull {
            it.isEnabled && apiKeyManager.hasKey(it.id) && (boundKeyIds.isEmpty() || it.id in boundKeyIds)
        } ?: keys.firstOrNull { it.isEnabled && apiKeyManager.hasKey(it.id) }
            ?: return HealthCheckResult(ProviderHealthStatus.NOT_CONNECTED, "No active encrypted API key found.")
        val secret = apiKeyManager.getSecretForTransport(targetKey.id)
            ?: return HealthCheckResult(ProviderHealthStatus.INVALID_KEY, "Stored encrypted secret is missing.")

        val adapter = adapterRegistry.adapterFor(provider.apiFormat)
        val startedNs = System.nanoTime()
        val result = adapter.testFreeInference(provider, secret, freeModel)
        val elapsedMs = result.latencyMs ?: ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        val now = System.currentTimeMillis()
        val safeMsg = ApiKeyManager.redactSecrets(result.message, secret)

        val isProviderWideFailure = result.status == ProviderHealthStatus.INVALID_KEY ||
            result.status == ProviderHealthStatus.QUOTA_EXHAUSTED
        val fallbackResetAt = if (!result.inferenceSucceeded && isProviderWideFailure && result.status == ProviderHealthStatus.QUOTA_EXHAUSTED) {
            quotaManager.nextUtcDayResetMillis(now)
        } else {
            null
        }
        providerDao.updateProvider(
            provider.copy(
                healthStatus = when {
                    result.inferenceSucceeded -> ProviderHealthStatus.CONNECTED
                    isProviderWideFailure -> result.status
                    else -> provider.healthStatus
                },
                providerReportedQuota = result.quotaHeader ?: provider.providerReportedQuota,
                lastSuccessAt = if (result.inferenceSucceeded) now else provider.lastSuccessAt,
                lastError = if (result.inferenceSucceeded) null else if (isProviderWideFailure) safeMsg else provider.lastError,
                quotaResetAt = if (result.inferenceSucceeded) {
                    result.parsedQuota?.resetAtMillis ?: provider.quotaResetAt?.takeIf { it > now }
                } else {
                    result.parsedQuota?.resetAtMillis ?: fallbackResetAt ?: provider.quotaResetAt
                }
            )
        )

        val ownerAccepted = ModelRegistrationProfileCodec.isOwnerAccepted(freeModel.capabilityTestSummary)
        val errCategory = if (result.inferenceSucceeded) "" else AdapterCommon.classifyErrorCategory(result.status, result.httpCode, safeMsg)
        val permanentlyRejected = !ownerAccepted && !result.inferenceSucceeded && (
            result.status == ProviderHealthStatus.MODEL_UNAVAILABLE ||
                errCategory == "MODEL_ACCESS_DENIED" ||
                errCategory == "MODEL_RETIRED" ||
                errCategory == "MODEL_UNAVAILABLE" ||
                errCategory == "UNSUPPORTED_FORMAT"
            )
        val newSuccess = if (result.inferenceSucceeded) freeModel.successCount + 1 else freeModel.successCount
        val newFailure = if (result.inferenceSucceeded) freeModel.failureCount else freeModel.failureCount + 1
        val newAvgLatency = if (result.inferenceSucceeded) {
            computeRollingLatency(freeModel.avgLatencyMs, freeModel.successCount, elapsedMs)
        } else {
            freeModel.avgLatencyMs
        }
        val capSummary = if (result.inferenceSucceeded) {
            val base = result.registrationProfile?.let { ModelRegistrationProfileCodec.encode(it) }
                ?: "Text:OK (${elapsedMs}ms)"
            ModelRegistrationProfileCodec.withVerifiedKey(
                ModelRegistrationProfileCodec.preserveKeyContext(base, freeModel.capabilityTestSummary),
                targetKey.id
            )
        } else {
            ModelRegistrationProfileCodec.preserveKeyContext("Text:FAIL ($errCategory)", freeModel.capabilityTestSummary)
        }

        modelDao.updateModel(
            freeModel.copy(
                isEnabled = if (ownerAccepted) true else if (permanentlyRejected) false else freeModel.isEnabled,
                lastTestStatus = if (result.inferenceSucceeded) ProviderHealthStatus.CONNECTED else result.status,
                lastVerifiedAt = now,
                lastCheckedAt = now,
                lastSuccessfulInferenceAt = if (result.inferenceSucceeded) now else freeModel.lastSuccessfulInferenceAt,
                lastErrorCategory = errCategory,
                retryEligible = ownerAccepted || result.inferenceSucceeded || (!permanentlyRejected && result.status != ProviderHealthStatus.INVALID_KEY),
                successCount = newSuccess,
                failureCount = newFailure,
                avgLatencyMs = newAvgLatency,
                lastLatencyMs = if (result.inferenceSucceeded) elapsedMs else freeModel.lastLatencyMs,
                accountAccessStatus = when {
                    ownerAccepted -> "OWNER_ACCEPTED"
                    result.inferenceSucceeded -> "ACCESSIBLE"
                    permanentlyRejected -> "UNAVAILABLE"
                    else -> freeModel.accountAccessStatus
                },
                statusReason = if (result.inferenceSucceeded) freeModel.statusReason else safeMsg,
                capabilityTestSummary = capSummary
            )
        )
        if (!result.inferenceSucceeded) {
            quotaManager.recordFailure(
                provider = provider,
                keyId = targetKey.id,
                modelId = freeModel.modelId,
                taskType = AiTaskType.GENERAL_CHAT,
                status = result.status,
                httpCode = result.httpCode,
                parsedQuota = result.parsedQuota,
                nowMillis = now
            )
        }
        reclassifyProviderModels(provider.id)
        return result.copy(message = safeMsg, latencyMs = elapsedMs)
    }

    suspend fun inspectModelDetails(
        providerId: String,
        model: AiModelEntity,
        allowBillableExecution: Boolean = false
    ): ModelCapabilityTestResult = testSingleModel(
        providerId = providerId,
        model = model,
        allowBillableExecution = allowBillableExecution,
        testJsonCapability = false
    )

    suspend fun testSingleModel(
        providerId: String,
        model: AiModelEntity,
        allowBillableExecution: Boolean = false,
        testJsonCapability: Boolean = false
    ): ModelCapabilityTestResult {
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return ModelCapabilityTestResult(
                healthResult = HealthCheckResult(ProviderHealthStatus.UNKNOWN_STATUS, "Encrypted storage unavailable.")
            )
        }
        val provider = providerDao.getProviderById(providerId)
            ?: return ModelCapabilityTestResult(HealthCheckResult(ProviderHealthStatus.UNKNOWN_STATUS, "Provider not found."))

        val keys = keyDao.getKeysForProvider(providerId)
        val boundKeyIds = ModelRegistrationProfileCodec.discoveredKeyIds(model.capabilityTestSummary)
        val targetKey = keys.firstOrNull {
            it.isEnabled && apiKeyManager.hasKey(it.id) && (boundKeyIds.isEmpty() || it.id in boundKeyIds)
        } ?: keys.firstOrNull { it.isEnabled && apiKeyManager.hasKey(it.id) }
            ?: return ModelCapabilityTestResult(HealthCheckResult(ProviderHealthStatus.NOT_CONNECTED, "No active API key found."))

        val secret = apiKeyManager.getSecretForTransport(targetKey.id)
            ?: return ModelCapabilityTestResult(HealthCheckResult(ProviderHealthStatus.INVALID_KEY, "Encrypted secret missing."))

        val ents = entitlementDao.getEntitlementsForProvider(providerId)
        val usages = quotaUsageDao.getQuotaUsageForProvider(providerId)
        val eval = ModelPolicyEngine.evaluateModel(provider, model, ents, usages, hasValidKey = true)

        val adapter = adapterRegistry.adapterFor(provider.apiFormat)
        val startedNs = System.nanoTime()
        val testRes = adapter.testModelExecution(
            provider = provider,
            apiKey = secret,
            model = model,
            policyEvaluation = eval,
            allowBillableExecution = allowBillableExecution,
            testJsonCapability = testJsonCapability
        )
        val elapsedMs = testRes.latencyMs ?: ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        val now = System.currentTimeMillis()
        val safeMsg = ApiKeyManager.redactSecrets(testRes.healthResult.message, secret)
        val errCategory = if (testRes.basicTextSucceeded) {
            ""
        } else {
            AdapterCommon.classifyErrorCategory(
                testRes.healthResult.status,
                testRes.healthResult.httpCode,
                safeMsg
            )
        }
        val ownerAccepted = ModelRegistrationProfileCodec.isOwnerAccepted(model.capabilityTestSummary)
        val autoAcceptFromBillableConfirm = allowBillableExecution && testRes.basicTextSucceeded
        val finalOwnerAccepted = ownerAccepted || autoAcceptFromBillableConfirm
        val permanentlyRejected = !finalOwnerAccepted && !testRes.basicTextSucceeded && (
            testRes.healthResult.status == ProviderHealthStatus.MODEL_UNAVAILABLE ||
                errCategory == "MODEL_ACCESS_DENIED" ||
                errCategory == "MODEL_RETIRED" ||
                errCategory == "MODEL_UNAVAILABLE" ||
                errCategory == "UNSUPPORTED_FORMAT"
            )
        val rawCapSummary = if (testRes.basicTextSucceeded) {
            val base = testRes.registrationProfile?.let { ModelRegistrationProfileCodec.encode(it) }
                ?: buildString {
                    append("Text:OK (${elapsedMs}ms)")
                    testRes.jsonModeSupported?.let { append(if (it) " · JSON:OK" else " · JSON:UNSUPPORTED") }
                }
            ModelRegistrationProfileCodec.withVerifiedKey(
                ModelRegistrationProfileCodec.preserveKeyContext(base, model.capabilityTestSummary),
                targetKey.id
            )
        } else {
            ModelRegistrationProfileCodec.preserveKeyContext("Text:FAIL ($errCategory)", model.capabilityTestSummary)
        }
        val capSummary = if (autoAcceptFromBillableConfirm) {
            ModelRegistrationProfileCodec.withOwnerAcceptance(rawCapSummary, accepted = true)
        } else {
            rawCapSummary
        }
        if (testRes.healthResult.quotaHeader != null || testRes.healthResult.parsedQuota != null) {
            providerDao.updateProvider(
                provider.copy(
                    providerReportedQuota = testRes.healthResult.quotaHeader ?: provider.providerReportedQuota,
                    quotaResetAt = testRes.healthResult.parsedQuota?.resetAtMillis ?: provider.quotaResetAt
                )
            )
        }
        modelDao.updateModel(
            model.copy(
                isEnabled = if (finalOwnerAccepted || testRes.basicTextSucceeded) true else if (permanentlyRejected) false else model.isEnabled,
                supportsJsonMode = testRes.jsonModeSupported ?: model.supportsJsonMode,
                lastTestStatus = if (testRes.basicTextSucceeded) ProviderHealthStatus.CONNECTED else testRes.healthResult.status,
                lastVerifiedAt = now,
                lastCheckedAt = now,
                lastSuccessfulInferenceAt = if (testRes.basicTextSucceeded) now else model.lastSuccessfulInferenceAt,
                lastErrorCategory = errCategory,
                retryEligible = finalOwnerAccepted || testRes.basicTextSucceeded ||
                    (!permanentlyRejected && testRes.healthResult.status != ProviderHealthStatus.INVALID_KEY),
                successCount = if (testRes.basicTextSucceeded) model.successCount + 1 else model.successCount,
                failureCount = if (testRes.basicTextSucceeded) model.failureCount else model.failureCount + 1,
                avgLatencyMs = if (testRes.basicTextSucceeded) {
                    computeRollingLatency(model.avgLatencyMs, model.successCount, elapsedMs)
                } else {
                    model.avgLatencyMs
                },
                lastLatencyMs = if (testRes.basicTextSucceeded) elapsedMs else model.lastLatencyMs,
                capabilityTestSummary = capSummary,
                statusReason = if (testRes.basicTextSucceeded) model.statusReason else safeMsg,
                accountAccessStatus = when {
                    finalOwnerAccepted -> "OWNER_ACCEPTED"
                    testRes.basicTextSucceeded -> "ACCESSIBLE"
                    permanentlyRejected -> "UNAVAILABLE"
                    else -> model.accountAccessStatus
                }
            )
        )
        reclassifyProviderModels(providerId)
        return testRes.copy(
            healthResult = testRes.healthResult.copy(message = safeMsg, latencyMs = elapsedMs),
            latencyMs = elapsedMs
        )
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

    suspend fun discoverModelsForProvider(
        providerId: String,
        specificKeyId: String? = null
    ): Result<Int> {
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return Result.failure(IllegalStateException("err_secure_storage_unavailable"))
        }
        val provider = providerDao.getProviderById(providerId)
            ?: return Result.failure(IllegalArgumentException("Provider not found"))

        val keys = keyDao.getKeysForProvider(providerId)
        val activeKeyIds = keys.filter { it.isEnabled && apiKeyManager.hasKey(it.id) }.map { it.id }.toSet()
        val key = (if (specificKeyId != null) {
            keys.firstOrNull { it.id == specificKeyId && it.isEnabled && apiKeyManager.hasKey(it.id) }
        } else null) ?: keys.firstOrNull { it.isEnabled && apiKeyManager.hasKey(it.id) }
            ?: return Result.failure(IllegalStateException("Add and enable an API key first."))
        val secret = apiKeyManager.getSecretForTransport(key.id)
            ?: return Result.failure(IllegalStateException("Encrypted key missing. Please re-add key."))

        modelDao.purgeUnusedSeededBuiltInModels()

        val adapter = adapterRegistry.adapterFor(provider.apiFormat)
        val discoveredResult = adapter.discoverModels(provider, secret)
        val now = System.currentTimeMillis()
        return discoveredResult.fold(
            onSuccess = { list ->
                val existing = modelDao.getModelsForProvider(providerId)
                val hasDefault = existing.any { it.isDefault && it.isEnabled }
                val preferredNewDefaultId = if (!hasDefault) {
                    list.filter { it.isChatCapable && (it.isFreeVerified || it.isFreeTierEligible == true) }
                        .maxByOrNull { discoveredDefaultScore(it) }
                        ?.modelId
                } else null
                var addedCount = 0
                val returnedIds = list.map { it.modelId }.toSet()

                list.forEach { item ->
                    val found = modelDao.findByProviderAndModelId(providerId, item.modelId)
                    if (found == null) {
                        val makeDefault = !hasDefault && item.modelId == preferredNewDefaultId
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
                                isEnabled = item.isChatCapable,
                                isDefault = makeDefault,
                                isDiscovered = true,
                                lastTestStatus = ProviderHealthStatus.NOT_CONNECTED,
                                lastVerifiedAt = now,
                                lastCheckedAt = now,
                                lastSuccessfulInferenceAt = null,
                                isChatCapable = item.isChatCapable,
                                capabilityTestSummary = ModelRegistrationProfileCodec.withDiscoveredKey("", key.id)
                            )
                        )
                        addedCount++
                    } else {
                        val prevDkeys = ModelRegistrationProfileCodec.discoveredKeyIds(found.capabilityTestSummary)
                        val prevVerifiedKey = ModelRegistrationProfileCodec.verifiedKeyId(found.capabilityTestSummary)
                        val isNewKeyContext = key.id !in prevDkeys || (prevVerifiedKey != null && prevVerifiedKey != key.id)
                        val wasRetiredOrNeedsRevalidation = found.lastErrorCategory == "MODEL_RETIRED" ||
                            found.accountAccessStatus.equals("NEEDS_REVALIDATION", ignoreCase = true) ||
                            found.accountAccessStatus.equals("SEEDED_REMOVED", ignoreCase = true) ||
                            (found.accountAccessStatus.equals("UNAVAILABLE", ignoreCase = true) && isNewKeyContext)
                        val keepVerifiedSuccess = !isNewKeyContext && found.lastSuccessfulInferenceAt != null
                        val updatedCapSummary = ModelRegistrationProfileCodec.withDiscoveredKey(
                            found.capabilityTestSummary,
                            key.id
                        )
                        val isOwnerAccepted = ModelRegistrationProfileCodec.isOwnerAccepted(found.capabilityTestSummary)
                        modelDao.updateModel(
                            found.copy(
                                displayName = item.displayName.ifBlank { found.displayName },
                                modelFamily = item.modelFamily.ifBlank { found.modelFamily },
                                contextWindow = item.contextWindow ?: found.contextWindow,
                                maxOutputTokens = item.maxOutputTokens ?: found.maxOutputTokens,
                                inputPricePerMillionUsd = item.inputPricePerMillionUsd ?: found.inputPricePerMillionUsd,
                                outputPricePerMillionUsd = item.outputPricePerMillionUsd ?: found.outputPricePerMillionUsd,
                                freeTierEligible = item.isFreeTierEligible ?: found.freeTierEligible,
                                accountAccessStatus = when {
                                    isOwnerAccepted -> "OWNER_ACCEPTED"
                                    keepVerifiedSuccess && item.isChatCapable -> "ACCESSIBLE"
                                    else -> item.accountAccessStatus
                                },
                                supportedEndpoint = item.supportedEndpoint.ifBlank { found.supportedEndpoint },
                                supportsJsonMode = item.supportsJsonMode && found.lastErrorCategory != "UNSUPPORTED_CAPABILITY",
                                supportsVision = item.supportsVision || found.supportsVision,
                                supportsTools = item.supportsTools || found.supportsTools,
                                supportsStreaming = item.supportsStreaming || found.supportsStreaming,
                                supportsAudio = item.supportsAudio || found.supportsAudio,
                                supportsEmbeddings = item.supportsEmbeddings || found.supportsEmbeddings,
                                supportsReasoning = item.supportsReasoning || found.supportsReasoning,
                                isFreeVerified = item.isFreeVerified || found.isFreeVerified,
                                isDiscovered = true,
                                isChatCapable = item.isChatCapable,
                                isEnabled = if (!item.isChatCapable) false else if (wasRetiredOrNeedsRevalidation) true else found.isEnabled,
                                lastTestStatus = if (wasRetiredOrNeedsRevalidation || isNewKeyContext) ProviderHealthStatus.NOT_CONNECTED else found.lastTestStatus,
                                lastErrorCategory = if (wasRetiredOrNeedsRevalidation || isNewKeyContext) "" else found.lastErrorCategory,
                                retryEligible = if (wasRetiredOrNeedsRevalidation || isNewKeyContext) item.isChatCapable else found.retryEligible,
                                lastSuccessfulInferenceAt = if (keepVerifiedSuccess) found.lastSuccessfulInferenceAt else null,
                                lastVerifiedAt = now,
                                lastCheckedAt = now,
                                capabilityTestSummary = updatedCapSummary
                            )
                        )
                    }
                }

                // Remove current key's ownership from models absent in /models; retire if no other active key owns them
                existing.filter { !it.accountAccessStatus.equals("MANUAL", ignoreCase = true) && it.modelId !in returnedIds }
                    .forEach { retired ->
                        val (nextSummary, remainingKeys) = ModelRegistrationProfileCodec.withoutKeyContext(
                            retired.capabilityTestSummary,
                            key.id
                        )
                        val activeOwners = remainingKeys.filter { it in activeKeyIds }
                        if (activeOwners.isEmpty()) {
                            modelDao.updateModel(
                                retired.copy(
                                    isEnabled = false,
                                    isDefault = false,
                                    accountAccessStatus = "UNAVAILABLE",
                                    lastTestStatus = ProviderHealthStatus.MODEL_UNAVAILABLE,
                                    lastErrorCategory = "MODEL_RETIRED",
                                    retryEligible = false,
                                    lastSuccessfulInferenceAt = null,
                                    statusReason = "Model removed or unavailable for current API key in ${provider.displayName} /models catalog.",
                                    lastCheckedAt = now,
                                    capabilityTestSummary = nextSummary
                                )
                            )
                        } else {
                            modelDao.updateModel(
                                retired.copy(
                                    lastCheckedAt = now,
                                    capabilityTestSummary = nextSummary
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
                // Do not treat stale discovered models as available after a failed discovery for this key
                val existing = modelDao.getModelsForProvider(providerId)
                existing.filter { !it.accountAccessStatus.equals("MANUAL", ignoreCase = true) }.forEach { stale ->
                    val bound = ModelRegistrationProfileCodec.discoveredKeyIds(stale.capabilityTestSummary)
                    if (bound.isEmpty() || key.id in bound) {
                        modelDao.updateModel(
                            stale.copy(
                                isEnabled = false,
                                lastSuccessfulInferenceAt = null,
                                lastTestStatus = ProviderHealthStatus.NOT_CONNECTED,
                                accountAccessStatus = "NEEDS_REVALIDATION",
                                statusReason = "Discovery failed: $safeMsg",
                                lastCheckedAt = now
                            )
                        )
                    }
                }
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
                val affectedProviders = mutableSetOf(outcome.usedProvider.id)
                outcome.failedAttempts.forEach { fail ->
                    affectedProviders += fail.providerId
                    recordAttemptFailure(fail, taskType, now, escalateProviderHealth = false)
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

                // Update spend tracking & rolling model reliability telemetry
                val latency = outcome.response.latencyMs
                val baseProviderSpent = ModelPolicyEngine.effectiveProviderPaidSpent(outcome.usedProvider, now)
                val updatedProvider = outcome.usedProvider.copy(
                    healthStatus = ProviderHealthStatus.CONNECTED,
                    requestCountEstimate = outcome.usedProvider.requestCountEstimate + 1,
                    totalTokensReported = outcome.usedProvider.totalTokensReported + (outcome.response.totalTokens ?: 0),
                    providerReportedQuota = outcome.response.providerQuotaHeader ?: outcome.usedProvider.providerReportedQuota,
                    lastSuccessAt = now,
                    lastError = null,
                    paidSpentUsd = baseProviderSpent + outcome.estimatedCostUsd,
                    quotaResetAt = outcome.response.parsedQuota?.resetAtMillis ?: outcome.usedProvider.quotaResetAt?.takeIf { it > now }
                )
                providerDao.updateProvider(updatedProvider)

                keyDao.updateKey(
                    outcome.usedKey.copy(
                        healthStatus = ProviderHealthStatus.CONNECTED,
                        lastSuccessAt = now,
                        lastError = null
                    )
                )
                val updatedSummary = if (!outcome.response.systemInstructionSupported) {
                    ModelRegistrationProfileCodec.withSystemInstructionSupported(
                        outcome.usedModel.capabilityTestSummary,
                        supported = false
                    )
                } else {
                    outcome.usedModel.capabilityTestSummary
                }
                val keyBoundSummary = ModelRegistrationProfileCodec.withVerifiedKey(
                    updatedSummary,
                    outcome.usedKey.id
                )
                val baseModelSpent = ModelPolicyEngine.effectiveModelPaidSpent(outcome.usedProvider, outcome.usedModel, now)
                modelDao.updateModel(
                    outcome.usedModel.copy(
                        lastTestStatus = ProviderHealthStatus.CONNECTED,
                        accountAccessStatus = "ACCESSIBLE",
                        paidSpentUsd = baseModelSpent + outcome.estimatedCostUsd,
                        lastVerifiedAt = now,
                        lastCheckedAt = now,
                        lastSuccessfulInferenceAt = now,
                        lastErrorCategory = "",
                        retryEligible = true,
                        successCount = outcome.usedModel.successCount + 1,
                        avgLatencyMs = latency?.let { computeRollingLatency(outcome.usedModel.avgLatencyMs, outcome.usedModel.successCount, it) }
                            ?: outcome.usedModel.avgLatencyMs,
                        lastLatencyMs = latency ?: outcome.usedModel.lastLatencyMs,
                        capabilityTestSummary = keyBoundSummary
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
                affectedProviders.forEach { reclassifyProviderModels(it) }
            }
            is AiRoutingOutcome.Failure -> {
                val affectedProviders = mutableSetOf<String>()
                outcome.failedAttempts.forEach { fail ->
                    affectedProviders += fail.providerId
                    recordAttemptFailure(fail, taskType, now, escalateProviderHealth = true)
                    if (fail.status == ProviderHealthStatus.INVALID_KEY) {
                        keyDao.getKeyById(fail.keyId)?.let { k ->
                            keyDao.updateKey(k.copy(healthStatus = fail.status, lastError = fail.reason))
                        }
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
                affectedProviders.forEach { reclassifyProviderModels(it) }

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

    private suspend fun recordAttemptFailure(
        fail: com.gyama.app.core.ai.RoutingAttemptFailure,
        taskType: AiTaskType,
        now: Long,
        escalateProviderHealth: Boolean
    ) {
        modelDao.findByProviderAndModelId(fail.providerId, fail.modelId)?.let { m ->
            val ownerAccepted = ModelRegistrationProfileCodec.isOwnerAccepted(m.capabilityTestSummary)
            val permanentlyBlockedModel = !ownerAccepted && (
                fail.status == ProviderHealthStatus.MODEL_UNAVAILABLE ||
                    fail.errorCategory == "MODEL_UNAVAILABLE" ||
                    fail.errorCategory == "MODEL_ACCESS_DENIED" ||
                    fail.errorCategory == "MODEL_RETIRED" ||
                    fail.errorCategory == "UNSUPPORTED_FORMAT"
                )
            modelDao.updateModel(
                m.copy(
                    isEnabled = if (ownerAccepted) true else if (permanentlyBlockedModel) false else m.isEnabled,
                    lastTestStatus = if (fail.errorCategory == "UNSUPPORTED_CAPABILITY") m.lastTestStatus else fail.status,
                    lastCheckedAt = now,
                    lastErrorCategory = fail.errorCategory,
                    retryEligible = ownerAccepted || (!permanentlyBlockedModel && fail.status != ProviderHealthStatus.INVALID_KEY),
                    failureCount = m.failureCount + 1,
                    supportsJsonMode = if (fail.errorCategory == "UNSUPPORTED_CAPABILITY") false else m.supportsJsonMode,
                    accountAccessStatus = when {
                        ownerAccepted -> "OWNER_ACCEPTED"
                        permanentlyBlockedModel -> "UNAVAILABLE"
                        else -> m.accountAccessStatus
                    },
                    statusReason = fail.reason
                )
            )
        }

        providerDao.getProviderById(fail.providerId)?.let { p ->
            val lowerReason = fail.reason.lowercase()
            val isModelScopedRateLimit = fail.status == ProviderHealthStatus.RATE_LIMITED &&
                (fail.parsedQuota?.remainingRequests == null || fail.parsedQuota.remainingRequests > 0) &&
                (lowerReason.contains("for model") ||
                    lowerReason.contains("on model") ||
                    lowerReason.contains("model '") ||
                    lowerReason.contains("model `") ||
                    lowerReason.contains("tokens per minute"))
            val accountWideLimit = fail.status == ProviderHealthStatus.INVALID_KEY ||
                fail.status == ProviderHealthStatus.QUOTA_EXHAUSTED ||
                (fail.status == ProviderHealthStatus.RATE_LIMITED &&
                    !isModelScopedRateLimit &&
                    (fail.parsedQuota?.retryAfterSeconds != null || fail.parsedQuota?.remainingRequests == 0))
            val isPerModelOnlyFailure = isModelScopedRateLimit ||
                fail.status == ProviderHealthStatus.MODEL_UNAVAILABLE ||
                fail.errorCategory == "MODEL_ACCESS_DENIED" ||
                fail.errorCategory == "MODEL_RETIRED" ||
                fail.errorCategory == "UNSUPPORTED_FORMAT"
            val shouldUpdateProviderHealth = accountWideLimit ||
                (escalateProviderHealth && !isPerModelOnlyFailure)

            val recordedCooldown = quotaManager.recordFailure(
                provider = p,
                keyId = fail.keyId,
                modelId = if (accountWideLimit) "" else fail.modelId,
                taskType = taskType,
                status = fail.status,
                httpCode = fail.httpCode,
                parsedQuota = fail.parsedQuota,
                nowMillis = now
            )
            val resolvedResetAt = fail.parsedQuota?.resetAtMillis
                ?: recordedCooldown?.takeIf { shouldUpdateProviderHealth || accountWideLimit }
                ?: p.quotaResetAt

            providerDao.updateProvider(
                p.copy(
                    healthStatus = if (shouldUpdateProviderHealth) fail.status else p.healthStatus,
                    providerReportedQuota = fail.quotaHeader ?: p.providerReportedQuota,
                    lastError = if (shouldUpdateProviderHealth) fail.reason else p.lastError,
                    quotaResetAt = resolvedResetAt
                )
            )
        }
    }

    private fun computeRollingLatency(prevAvg: Long?, prevSuccessCount: Int, latestMs: Long): Long {
        if (prevAvg == null || prevSuccessCount <= 0) return latestMs
        val clampedCount = prevSuccessCount.coerceAtMost(9)
        return ((prevAvg * clampedCount) + latestMs) / (clampedCount + 1)
    }

    suspend fun executeAgentPrompt(
        request: AiRequest,
        preferredProviderId: String? = null,
        preferredModelId: String? = null
    ): AiRoutingOutcome {
        val cleanPrompt = request.prompt.trim()
        if (cleanPrompt.isEmpty()) {
            return AiRoutingOutcome.Failure("ai_empty_prompt", "Prompt cannot be empty.")
        }

        val providers = providerDao.getAllProvidersSnapshot()
        val allKeys = keyDao.getAllKeysSnapshot()
        val allModels = modelDao.getAllModelsSnapshot()
        val allEntitlements = entitlementDao.getAllEntitlementsSnapshot()
        val allUsages = quotaUsageDao.getAllQuotaUsageSnapshot()
        val now = System.currentTimeMillis()

        val outcome = routingEngine.routeAndExecute(
            providers = providers,
            keys = allKeys,
            models = allModels,
            request = request.copy(prompt = cleanPrompt),
            preferredProviderId = preferredProviderId,
            preferredModelId = preferredModelId,
            entitlements = allEntitlements,
            usageRecords = allUsages,
            nowMillis = now
        )

        when (outcome) {
            is AiRoutingOutcome.Success -> {
                val affectedProviders = mutableSetOf(outcome.usedProvider.id)
                outcome.failedAttempts.forEach { fail ->
                    affectedProviders += fail.providerId
                    recordAttemptFailure(fail, request.taskType, now, escalateProviderHealth = false)
                }
                val latency = outcome.response.latencyMs
                val baseProviderSpent = ModelPolicyEngine.effectiveProviderPaidSpent(outcome.usedProvider, now)
                val updatedProvider = outcome.usedProvider.copy(
                    healthStatus = ProviderHealthStatus.CONNECTED,
                    requestCountEstimate = outcome.usedProvider.requestCountEstimate + 1,
                    totalTokensReported = outcome.usedProvider.totalTokensReported + (outcome.response.totalTokens ?: 0),
                    providerReportedQuota = outcome.response.providerQuotaHeader ?: outcome.usedProvider.providerReportedQuota,
                    lastSuccessAt = now,
                    lastError = null,
                    paidSpentUsd = baseProviderSpent + outcome.estimatedCostUsd,
                    quotaResetAt = outcome.response.parsedQuota?.resetAtMillis ?: outcome.usedProvider.quotaResetAt?.takeIf { it > now }
                )
                providerDao.updateProvider(updatedProvider)
                keyDao.updateKey(
                    outcome.usedKey.copy(
                        healthStatus = ProviderHealthStatus.CONNECTED,
                        lastSuccessAt = now,
                        lastError = null
                    )
                )
                val updatedSummary = if (!outcome.response.systemInstructionSupported) {
                    ModelRegistrationProfileCodec.withSystemInstructionSupported(
                        outcome.usedModel.capabilityTestSummary,
                        supported = false
                    )
                } else {
                    outcome.usedModel.capabilityTestSummary
                }
                val keyBoundSummary = ModelRegistrationProfileCodec.withVerifiedKey(
                    updatedSummary,
                    outcome.usedKey.id
                )
                val baseModelSpent = ModelPolicyEngine.effectiveModelPaidSpent(outcome.usedProvider, outcome.usedModel, now)
                modelDao.updateModel(
                    outcome.usedModel.copy(
                        lastTestStatus = ProviderHealthStatus.CONNECTED,
                        accountAccessStatus = "ACCESSIBLE",
                        paidSpentUsd = baseModelSpent + outcome.estimatedCostUsd,
                        lastVerifiedAt = now,
                        lastCheckedAt = now,
                        lastSuccessfulInferenceAt = now,
                        lastErrorCategory = "",
                        retryEligible = true,
                        successCount = outcome.usedModel.successCount + 1,
                        avgLatencyMs = latency?.let { computeRollingLatency(outcome.usedModel.avgLatencyMs, outcome.usedModel.successCount, it) }
                            ?: outcome.usedModel.avgLatencyMs,
                        lastLatencyMs = latency ?: outcome.usedModel.lastLatencyMs,
                        capabilityTestSummary = keyBoundSummary
                    )
                )
                quotaManager.recordSuccess(
                    provider = updatedProvider,
                    keyId = outcome.usedKey.id,
                    modelId = outcome.usedModel.modelId,
                    taskType = request.taskType,
                    response = outcome.response,
                    estimatedCostUsd = outcome.estimatedCostUsd,
                    nowMillis = now
                )
                affectedProviders.forEach { reclassifyProviderModels(it) }
            }
            is AiRoutingOutcome.Failure -> {
                val affectedProviders = mutableSetOf<String>()
                outcome.failedAttempts.forEach { fail ->
                    affectedProviders += fail.providerId
                    recordAttemptFailure(fail, request.taskType, now, escalateProviderHealth = true)
                    if (fail.status == ProviderHealthStatus.INVALID_KEY) {
                        keyDao.getKeyById(fail.keyId)?.let { k ->
                            keyDao.updateKey(k.copy(healthStatus = fail.status, lastError = fail.reason))
                        }
                    }
                }
                affectedProviders.forEach { reclassifyProviderModels(it) }
            }
        }
        return outcome
    }

    suspend fun getOperationalKnowledgeSnapshot(): List<OperationalKnowledgeEntity> =
        knowledgeDao.getKnowledgeSnapshot()

    suspend fun recordFactoryKnowledge(
        providerId: String = "gyama_factory",
        providerName: String = "GYAMA Autonomous Factory",
        modelId: String = "verifier",
        taskType: AiTaskType = AiTaskType.PROJECT_PLANNING,
        succeeded: Boolean,
        summary: String,
        failureReason: String? = null,
        errorCategory: String = "",
        recoveryAction: String = "",
        recoverySucceeded: Boolean? = null
    ) {
        knowledgeDao.insert(
            OperationalKnowledgeEntity(
                providerId = providerId,
                providerName = providerName,
                modelId = modelId,
                taskType = taskType,
                succeeded = succeeded,
                summary = ApiKeyManager.redactSecrets(summary),
                failureReason = failureReason?.let { ApiKeyManager.redactSecrets(it) },
                errorCategory = errorCategory,
                recoveryAction = ApiKeyManager.redactSecrets(recoveryAction),
                recoverySucceeded = recoverySucceeded
            )
        )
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

    private fun discoveredDefaultScore(model: DiscoveredModel): Int {
        val idLower = model.modelId.lowercase()
        var score = 0
        if (model.isFreeVerified || model.isFreeTierEligible == true) score += 20
        val isWeakRegionalOrSmall = idLower.contains("allam") ||
            (idLower.contains("7b") && !idLower.contains("coder")) ||
            idLower.contains("3b") ||
            idLower.contains("1b")
        val isStrongPrimary = idLower.contains("llama-3.3-70b") ||
            idLower.contains("gpt-oss-120b") ||
            idLower.contains("llama-4") ||
            idLower.contains("qwen") ||
            idLower.contains("deepseek") ||
            idLower.contains("gemini-2.5") ||
            idLower.contains("70b")
        if (isStrongPrimary) score += 30
        else if (isWeakRegionalOrSmall) score -= 25
        else score += 10
        return score
    }

    companion object {
        const val CATALOG_REFRESH_INTERVAL_MS = 6L * 60L * 60L * 1000L // 6 hours
        const val ONBOARDING_PROBE_COOLDOWN_MS = 5L * 60L * 1000L // 5 minutes
        const val DEFAULT_ONBOARDING_BATCH_PROBE_LIMIT = 8
    }
}
