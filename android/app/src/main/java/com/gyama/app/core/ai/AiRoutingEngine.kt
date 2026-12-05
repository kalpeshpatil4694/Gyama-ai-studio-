package com.gyama.app.core.ai

import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiEntitlementEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.AiQuotaUsageEntity

data class RoutingCandidate(
    val provider: AiProviderEntity,
    val key: AiApiKeyEntity,
    val model: AiModelEntity,
    val costClassification: CostClassification,
    val policyEvaluation: ModelPolicyEvaluation,
    val priorityRank: Int = 0
)

data class RoutingAttemptFailure(
    val providerId: String,
    val providerName: String,
    val keyId: String,
    val modelId: String,
    val status: ProviderHealthStatus,
    val reason: String,
    val quotaHeader: String? = null,
    val parsedQuota: ParsedRateLimitHeaders? = null,
    val httpCode: Int? = null,
    val errorCategory: String = ""
)

sealed interface AiRoutingOutcome {
    data class Success(
        val response: AiResponse,
        val usedProvider: AiProviderEntity,
        val usedKey: AiApiKeyEntity,
        val usedModel: AiModelEntity,
        val costClassification: CostClassification,
        val policyStatus: ModelAvailabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
        val estimatedCostUsd: Double = 0.0,
        val failedAttempts: List<RoutingAttemptFailure> = emptyList()
    ) : AiRoutingOutcome

    data class Failure(
        val errorKey: String,
        val detailMessage: String,
        val failedAttempts: List<RoutingAttemptFailure> = emptyList(),
        val suggestedAlternatives: List<String> = emptyList(),
        val earliestResetAtMillis: Long? = null,
        val requiresPaidApproval: Boolean = false
    ) : AiRoutingOutcome
}

/**
 * Provider-Independent Smart Model Routing & Zero-Unauthorized-Billing Engine.
 *
 * Priority order:
 * 1. READY_FREE_QUOTA (verified free tier / free quota)
 * 2. READY_SUBSCRIPTION (verified or declared active subscription)
 * 3. READY_CREDITS (verified or declared positive credit balance)
 * 4. PAID_APPROVAL_REQUIRED ONLY when explicitly authorized AND within spending cap AND `allowBillableExecution = true` (or explicit provider/model cap enabled).
 *
 * Never silently switches to billable usage when free/covered models are exhausted.
 */
class AiRoutingEngine(
    private val adapterRegistry: ProviderAdapterRegistry,
    private val apiKeyManager: ApiKeyManager,
    private val quotaManager: QuotaManager = QuotaManager(),
    private val maxAttempts: Int = MAX_ROUTING_ATTEMPTS
) {

    fun isProviderEligibleForZeroCost(provider: AiProviderEntity): Boolean {
        if (!provider.isEnabled || provider.isManuallyPaused) return false
        if (!ProviderSecurityValidator.isProtocolSupportedForExecution(provider.apiFormat)) return false
        return provider.freeTierStatus == FreeTierStatus.FREE_VERIFIED ||
            provider.freeTierStatus == FreeTierStatus.FREE_LIMITED
    }

    fun isModelEligibleForZeroCost(provider: AiProviderEntity, model: AiModelEntity): Boolean {
        if (!model.isEnabled) return false
        return FreeCostPolicyValidator.evaluate(provider, model).eligibleForAutoRouting
    }

    fun buildCandidates(
        providers: List<AiProviderEntity>,
        keys: List<AiApiKeyEntity>,
        models: List<AiModelEntity>,
        request: AiRequest,
        preferredProviderId: String? = null,
        preferredModelId: String? = null,
        entitlements: List<AiEntitlementEntity> = emptyList(),
        usageRecords: List<AiQuotaUsageEntity> = emptyList(),
        nowMillis: Long = System.currentTimeMillis(),
        limit: Int = maxAttempts
    ): List<RoutingCandidate> {
        if (!apiKeyManager.isSecureStorageAvailable()) return emptyList()
        // Reject unimplemented runtime capabilities immediately so routing never pretends they work
        if (request.requireVision || request.requireTools || request.requireAudio || request.requireEmbeddings || request.requireStreaming) {
            return emptyList()
        }

        val estimatedInputTokens = ((request.prompt.length + request.history.sumOf { it.content.length }) / 4).coerceAtLeast(16)
        val requiredContext = estimatedInputTokens + request.maxTokens

        val activeProviders = providers.filter {
            it.isEnabled &&
                !it.isManuallyPaused &&
                ProviderSecurityValidator.isProtocolSupportedForExecution(it.apiFormat)
        }

        val allCandidates = mutableListOf<RoutingCandidate>()

        for (provider in activeProviders) {
            val providerKeys = keys.filter {
                it.providerId == provider.id &&
                    it.isEnabled &&
                    it.healthStatus != ProviderHealthStatus.INVALID_KEY &&
                    apiKeyManager.hasKey(it.id)
            }
            if (providerKeys.isEmpty()) continue

            val providerModels = models.filter {
                val ownerAccepted = ModelRegistrationProfileCodec.isOwnerAccepted(it.capabilityTestSummary)
                it.providerId == provider.id &&
                    it.isEnabled &&
                    it.isChatCapable &&
                    (ownerAccepted || it.isDiscovered || it.accountAccessStatus.equals("MANUAL", ignoreCase = true)) &&
                    !it.accountAccessStatus.equals("NON_CHAT", ignoreCase = true) &&
                    (ownerAccepted || (
                        !it.accountAccessStatus.equals("UNAVAILABLE", ignoreCase = true) &&
                            !it.accountAccessStatus.equals("NEEDS_REVALIDATION", ignoreCase = true) &&
                            !it.accountAccessStatus.equals("SEEDED_REMOVED", ignoreCase = true)
                        ))
            }
            for (model in providerModels) {
                if (model.modelId in request.excludedModelIds) continue
                // Capability checks
                if (request.requireJsonMode && !model.supportsJsonMode) continue
                if (request.requireReasoning && !model.supportsReasoning) continue
                // Context sufficiency check (if model reports contextWindow)
                if (model.contextWindow != null && model.contextWindow < requiredContext) continue
                // Quota & cooldown check
                if (!quotaManager.canFinishWithinQuota(provider, model, usageRecords, request.maxTokens, nowMillis)) continue

                // Strict per-key isolation: if model has discovered key bindings, never pair with unrelated keys
                val boundKeyIds = ModelRegistrationProfileCodec.discoveredKeyIds(model.capabilityTestSummary)
                val eligibleKeys = if (boundKeyIds.isNotEmpty()) {
                    providerKeys.filter { it.id in boundKeyIds }
                } else {
                    providerKeys
                }
                if (eligibleKeys.isEmpty()) continue

                val eval = ModelPolicyEngine.evaluateModel(
                    provider = provider,
                    model = model,
                    entitlements = entitlements,
                    usageRecords = usageRecords,
                    hasValidKey = true,
                    nowMillis = nowMillis
                )

                val isZeroCostOrCovered = !eval.isBillable && (
                    eval.status == ModelAvailabilityStatus.READY_FREE_QUOTA ||
                        eval.status == ModelAvailabilityStatus.READY_SUBSCRIPTION ||
                        eval.status == ModelAvailabilityStatus.READY_CREDITS
                    )

                val isExplicitlyAuthorizedPaid = request.allowBillableExecution &&
                    eval.status == ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED &&
                    eval.eligibleForAutoRouting &&
                    eval.paidUsageAuthorization == PaidUsageAuthorizationState.ENABLED_WITH_CAP &&
                    (provider.paidUsageEnabled || model.paidUsageApproved)

                if (!isZeroCostOrCovered && !isExplicitlyAuthorizedPaid) continue

                // Check per-task spending cap and period cap whenever the model is billable (never allow <= 0.0 spend cap)
                if (eval.isBillable && !eval.subscriptionCovered && !eval.creditCovered) {
                    if (!request.allowBillableExecution) continue
                    val perTaskCap = provider.paidPerTaskLimitUsd
                    val estCost = eval.estimatedRequestCostUsd ?: 0.0
                    if (perTaskCap > 0.0 && estCost > perTaskCap) continue
                    val hasProviderCap = provider.paidUsageEnabled && provider.paidMaxSpendUsd > 0.0
                    val hasModelCap = model.paidUsageApproved && model.paidMaxSpendUsd > 0.0
                    if (!hasProviderCap && !hasModelCap) continue
                    val providerSpent = ModelPolicyEngine.effectiveProviderPaidSpent(provider, nowMillis)
                    val modelSpent = ModelPolicyEngine.effectiveModelPaidSpent(provider, model, nowMillis)
                    if (hasProviderCap && (providerSpent >= provider.paidMaxSpendUsd ||
                            providerSpent + estCost > provider.paidMaxSpendUsd)
                    ) {
                        continue
                    }
                    if (hasModelCap && (modelSpent >= model.paidMaxSpendUsd ||
                            modelSpent + estCost > model.paidMaxSpendUsd)
                    ) {
                        continue
                    }
                }

                val rank = when {
                    eval.status == ModelAvailabilityStatus.READY_FREE_QUOTA -> 0
                    eval.status == ModelAvailabilityStatus.READY_SUBSCRIPTION -> 1
                    eval.status == ModelAvailabilityStatus.READY_CREDITS -> 2
                    eval.status == ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED -> 3
                    else -> 9
                }

                for (key in eligibleKeys) {
                    allCandidates += RoutingCandidate(
                        provider = provider,
                        key = key,
                        model = model,
                        costClassification = eval.legacyCostClassification,
                        policyEvaluation = eval,
                        priorityRank = rank
                    )
                }
            }
        }

        return allCandidates
            .sortedWith(
                compareBy<RoutingCandidate> { it.priorityRank }
                    .thenByDescending { it.provider.id == preferredProviderId && it.model.modelId == preferredModelId }
                    .thenByDescending { it.provider.id == preferredProviderId }
                    .thenBy { it.provider.priorityOrder }
                    .thenByDescending { it.policyEvaluation.inferenceVerified && it.model.lastErrorCategory.isBlank() }
                    .thenByDescending { it.model.isDefault }
                    .thenByDescending { reliabilityScore(it.model) }
                    .thenByDescending { taskSuitabilityScore(it.model, request.taskType) }
                    .thenBy { it.model.avgLatencyMs ?: Long.MAX_VALUE }
                    .thenBy { it.model.displayName }
            )
            .take(limit)
    }

    private fun reliabilityScore(model: AiModelEntity): Int {
        val successes = model.successCount.coerceAtMost(20)
        val failures = model.failureCount.coerceAtMost(20)
        var score = (successes * 2) - (failures * 3)
        if (model.lastSuccessfulInferenceAt != null) score += 3
        if ((model.avgLatencyMs ?: Long.MAX_VALUE) <= 1_500L) score += 1
        return score
    }

    private fun taskSuitabilityScore(model: AiModelEntity, taskType: AiTaskType): Int {
        var score = 0
        val idLower = model.modelId.lowercase()
        if (taskType == AiTaskType.PROJECT_PLANNING || taskType == AiTaskType.REQUIREMENTS_DRAFTING) {
            if (model.supportsReasoning) score += 2
            if ((model.contextWindow ?: 0) >= 100_000) score += 1
            when {
                idLower.contains("120b") ||
                    idLower.contains("llama-3.3-70b") ||
                    idLower.contains("gemini-2.5-pro") ||
                    (idLower.contains("gemini-2.5-flash") && !idLower.contains("lite")) ||
                    idLower.contains("qwen-3-32b") ||
                    idLower.contains("qwen3-32b") ||
                    idLower.contains("deepseek") -> score += 4
                idLower.contains("gpt-oss-20b") ||
                    idLower.contains("8b-instant") ||
                    idLower.contains("flash-lite") -> score -= 1
                idLower.contains("allam") || (idLower.contains("7b") && !idLower.contains("coder")) -> score -= 4
            }
        }
        if (model.isFreeVerified || model.freeTierEligible == true) score += 1
        return score
    }

    suspend fun routeAndExecute(
        providers: List<AiProviderEntity>,
        keys: List<AiApiKeyEntity>,
        models: List<AiModelEntity>,
        request: AiRequest,
        preferredProviderId: String? = null,
        preferredModelId: String? = null,
        entitlements: List<AiEntitlementEntity> = emptyList(),
        usageRecords: List<AiQuotaUsageEntity> = emptyList(),
        nowMillis: Long = System.currentTimeMillis()
    ): AiRoutingOutcome {
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return AiRoutingOutcome.Failure(
                errorKey = "err_secure_storage_unavailable",
                detailMessage = "Encrypted API key storage is unavailable on this device. Cannot read API keys safely."
            )
        }

        if (request.requireVision || request.requireTools || request.requireAudio || request.requireEmbeddings || request.requireStreaming) {
            return AiRoutingOutcome.Failure(
                errorKey = "ai_capability_unsupported",
                detailMessage = "Requested capability (Vision, Tools, Audio, Embeddings, or Streaming) is not implemented in GYAMA execution yet."
            )
        }

        val candidates = buildCandidates(
            providers = providers,
            keys = keys,
            models = models,
            request = request,
            preferredProviderId = preferredProviderId,
            preferredModelId = preferredModelId,
            entitlements = entitlements,
            usageRecords = usageRecords,
            nowMillis = nowMillis,
            limit = Int.MAX_VALUE
        )

        if (candidates.isEmpty()) {
            val paidCandidates = models.filter { m ->
                val p = providers.firstOrNull { it.id == m.providerId } ?: return@filter false
                val isEligibleSource = (m.isDiscovered || m.accountAccessStatus.equals("MANUAL", ignoreCase = true)) &&
                    !m.accountAccessStatus.equals("NEEDS_REVALIDATION", ignoreCase = true) &&
                    !m.accountAccessStatus.equals("SEEDED_REMOVED", ignoreCase = true) &&
                    !m.accountAccessStatus.equals("UNAVAILABLE", ignoreCase = true)
                if (!isEligibleSource) return@filter false
                val boundKeys = ModelRegistrationProfileCodec.discoveredKeyIds(m.capabilityTestSummary)
                val hasKey = keys.any {
                    it.providerId == p.id &&
                        it.isEnabled &&
                        apiKeyManager.hasKey(it.id) &&
                        (boundKeys.isEmpty() || it.id in boundKeys)
                }
                val eval = ModelPolicyEngine.evaluateModel(p, m, entitlements, usageRecords, true, nowMillis)
                hasKey && (eval.requiresExplicitPaidApproval || (eval.isBillable && !request.allowBillableExecution))
            }
            // Match the same executable-provider filters used by buildCandidates().
            // routeAndExecute() has the original providers list, not buildCandidates()' local variable.
            val activeProviders = providers.filter {
                it.isEnabled &&
                    !it.isManuallyPaused &&
                    ProviderSecurityValidator.isProtocolSupportedForExecution(it.apiFormat)
            }
            val monthlyResetNeeded = activeProviders.any { p ->
                val hasKey = keys.any { it.providerId == p.id && it.isEnabled && apiKeyManager.hasKey(it.id) }
                if (!hasKey) false else {
                    val monthly = quotaManager.monthlyUsageTotals(p.id, usageRecords, nowMillis)
                    (p.monthlyRequestLimit != null && monthly.requestCount >= p.monthlyRequestLimit) ||
                        (p.monthlyTokenLimit != null && monthly.totalTokens >= p.monthlyTokenLimit)
                }
            }
            val earliestReset = buildList {
                usageRecords.mapNotNull { it.resetAtMillis ?: it.cooldownUntilMillis }
                    .filter { it > nowMillis }
                    .forEach { add(it) }
                activeProviders.mapNotNull { it.quotaResetAt }
                    .filter { it > nowMillis }
                    .forEach { add(it) }
                if (monthlyResetNeeded) {
                    add(quotaManager.nextUtcMonthResetMillis(nowMillis))
                }
            }.minOrNull()
            return AiRoutingOutcome.Failure(
                errorKey = "ai_no_ready_provider",
                detailMessage = if (paidCandidates.isNotEmpty()) {
                    "No free, subscription, or credit-covered model is currently eligible. ${paidCandidates.size} paid/unverified model(s) require explicit user approval and a spending cap."
                } else {
                    "No enabled AI provider/model with a stored encrypted API key and eligible quota is available. Paid usage remains disabled by default."
                },
                suggestedAlternatives = paidCandidates.take(3).map { it.modelId },
                earliestResetAtMillis = earliestReset,
                requiresPaidApproval = paidCandidates.isNotEmpty()
            )
        }

        val failures = mutableListOf<RoutingAttemptFailure>()
        val skippedInvalidKeys = mutableSetOf<String>()
        val skippedExhaustedProviders = mutableSetOf<String>()
        val attemptedPairs = mutableSetOf<String>()
        var minRequiredContextAfterOverflow = 0
        val allowPaidCandidates = candidates.any { it.policyEvaluation.isBillable }

        for (candidate in candidates) {
            if (attemptedPairs.size >= maxAttempts) break
            val pairKey = "${candidate.provider.id}::${candidate.model.modelId}::${candidate.key.id}"
            if (pairKey in attemptedPairs) continue
            if (candidate.key.id in skippedInvalidKeys) continue
            if (candidate.provider.id in skippedExhaustedProviders) continue
            if (minRequiredContextAfterOverflow > 0 &&
                candidate.model.contextWindow != null &&
                candidate.model.contextWindow <= minRequiredContextAfterOverflow
            ) {
                continue
            }

            // Re-verify policy invariant immediately before network execution:
            // Never allow silent switch to billable usage if request did not come from authorized paid candidate
            val eval = ModelPolicyEngine.evaluateModel(
                provider = candidate.provider,
                model = candidate.model,
                entitlements = entitlements,
                usageRecords = usageRecords,
                hasValidKey = true,
                nowMillis = nowMillis
            )
            if (!eval.eligibleForAutoRouting) continue
            if (eval.isBillable) {
                if (!request.allowBillableExecution) continue
                if (eval.paidUsageAuthorization != PaidUsageAuthorizationState.ENABLED_WITH_CAP) continue
                if (!allowPaidCandidates) continue
                if (!eval.subscriptionCovered && !eval.creditCovered) {
                    val estCost = eval.estimatedRequestCostUsd ?: 0.0
                    if (candidate.provider.paidPerTaskLimitUsd > 0.0 && estCost > candidate.provider.paidPerTaskLimitUsd) continue
                    val hasProviderCap = candidate.provider.paidUsageEnabled && candidate.provider.paidMaxSpendUsd > 0.0
                    val hasModelCap = candidate.model.paidUsageApproved && candidate.model.paidMaxSpendUsd > 0.0
                    if (!hasProviderCap && !hasModelCap) continue
                    val providerSpent = ModelPolicyEngine.effectiveProviderPaidSpent(candidate.provider, nowMillis)
                    val modelSpent = ModelPolicyEngine.effectiveModelPaidSpent(candidate.provider, candidate.model, nowMillis)
                    if (hasProviderCap && (providerSpent >= candidate.provider.paidMaxSpendUsd ||
                            providerSpent + estCost > candidate.provider.paidMaxSpendUsd)
                    ) continue
                    if (hasModelCap && (modelSpent >= candidate.model.paidMaxSpendUsd ||
                            modelSpent + estCost > candidate.model.paidMaxSpendUsd)
                    ) continue
                }
            }

            val secret = apiKeyManager.getSecretForTransport(candidate.key.id) ?: continue
            attemptedPairs += pairKey
            val adapter = adapterRegistry.adapterFor(candidate.provider.apiFormat)
            val effectiveRequest = if (!request.inlineSystemPrompt &&
                ModelRegistrationProfileCodec.requiresInlineSystemPrompt(candidate.model.capabilityTestSummary)
            ) {
                request.copy(inlineSystemPrompt = true)
            } else {
                request
            }
            val result = adapter.sendChat(
                provider = candidate.provider,
                apiKey = secret,
                modelId = candidate.model.modelId,
                request = effectiveRequest
            )
            if (result.isSuccess) {
                val resp = result.getOrThrow()
                val actualCostUsd = if (eval.isBillable) {
                    computeActualBillableCost(eval.publicPricing, resp)
                } else 0.0
                return AiRoutingOutcome.Success(
                    response = resp,
                    usedProvider = candidate.provider,
                    usedKey = candidate.key,
                    usedModel = candidate.model,
                    costClassification = candidate.costClassification,
                    policyStatus = eval.status,
                    estimatedCostUsd = actualCostUsd,
                    failedAttempts = failures
                )
            } else {
                val ex = result.exceptionOrNull()
                val aiEx = ex as? AiProviderException
                val status = aiEx?.healthStatus ?: ProviderHealthStatus.NETWORK_ERROR
                val safeReason = ApiKeyManager.redactSecrets(ex?.message ?: "Unknown provider error", secret)
                val category = AdapterCommon.classifyErrorCategory(status, aiEx?.httpCode, safeReason)

                // Isolate per-model failures: model-scoped TPM/RPM limits fall back to sibling models; only account-wide limits skip the provider
                val lowerReason = safeReason.lowercase()
                val isModelScopedRateLimit = status == ProviderHealthStatus.RATE_LIMITED &&
                    (aiEx?.parsedQuota?.remainingRequests == null || aiEx.parsedQuota.remainingRequests > 0) &&
                    (lowerReason.contains("for model") ||
                        lowerReason.contains("on model") ||
                        lowerReason.contains("model '") ||
                        lowerReason.contains("model `") ||
                        lowerReason.contains("tokens per minute"))
                val isProviderWideLimit = status == ProviderHealthStatus.QUOTA_EXHAUSTED ||
                    (status == ProviderHealthStatus.RATE_LIMITED &&
                        !isModelScopedRateLimit &&
                        (aiEx?.parsedQuota?.retryAfterSeconds != null || aiEx?.parsedQuota?.remainingRequests == 0))
                if (status == ProviderHealthStatus.INVALID_KEY) {
                    skippedInvalidKeys += candidate.key.id
                } else if (isProviderWideLimit) {
                    skippedExhaustedProviders += candidate.provider.id
                } else if (category == "CONTEXT_LENGTH_EXCEEDED") {
                    minRequiredContextAfterOverflow = maxOf(
                        minRequiredContextAfterOverflow,
                        candidate.model.contextWindow ?: 0
                    )
                }

                failures += RoutingAttemptFailure(
                    providerId = candidate.provider.id,
                    providerName = candidate.provider.displayName,
                    keyId = candidate.key.id,
                    modelId = candidate.model.modelId,
                    status = status,
                    reason = safeReason,
                    quotaHeader = aiEx?.quotaHeader,
                    parsedQuota = aiEx?.parsedQuota,
                    httpCode = aiEx?.httpCode,
                    errorCategory = category
                )
            }
        }

        val summary = failures.joinToString(" | ") { "${it.providerName} (${it.modelId}): ${it.reason}" }
        val earliestReset = failures.mapNotNull { it.parsedQuota?.resetAtMillis }.minOrNull()
        return AiRoutingOutcome.Failure(
            errorKey = "ai_all_providers_failed",
            detailMessage = summary.ifBlank { "All eligible AI models failed or reached quotas. No unauthorized paid fallback was attempted." },
            failedAttempts = failures,
            earliestResetAtMillis = earliestReset
        )
    }

    private fun computeActualBillableCost(pricing: PublicPricingInfo, response: AiResponse): Double {
        val inPrice = pricing.inputPricePerMillionUsd ?: 0.0
        val outPrice = pricing.outputPricePerMillionUsd ?: inPrice
        val inTok = response.promptTokens ?: 0
        val outTok = response.completionTokens ?: 0
        return (inTok / 1_000_000.0) * inPrice + (outTok / 1_000_000.0) * outPrice
    }

    companion object {
        const val MAX_ROUTING_ATTEMPTS = 8
    }
}
