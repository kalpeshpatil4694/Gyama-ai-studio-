package com.gyama.app.core.ai

import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity

data class RoutingCandidate(
    val provider: AiProviderEntity,
    val key: AiApiKeyEntity,
    val model: AiModelEntity,
    val costClassification: CostClassification
)

data class RoutingAttemptFailure(
    val providerId: String,
    val providerName: String,
    val keyId: String,
    val modelId: String,
    val status: ProviderHealthStatus,
    val reason: String,
    val quotaHeader: String? = null
)

sealed interface AiRoutingOutcome {
    data class Success(
        val response: AiResponse,
        val usedProvider: AiProviderEntity,
        val usedKey: AiApiKeyEntity,
        val usedModel: AiModelEntity,
        val costClassification: CostClassification,
        val failedAttempts: List<RoutingAttemptFailure> = emptyList()
    ) : AiRoutingOutcome

    data class Failure(
        val errorKey: String,
        val detailMessage: String,
        val failedAttempts: List<RoutingAttemptFailure> = emptyList()
    ) : AiRoutingOutcome
}

/**
 * Strict Zero-Cost Multi-Provider & Multi-Model Routing & Fallback Engine.
 *
 * STRICT ZERO-COST POLICY:
 * 1. Only models explicitly verified as free (`isFreeVerified == true` AND passing
 *    `FreeCostPolicyValidator.evaluate`) are eligible for automatic routing.
 * 2. `PAID_ONLY` and `UNKNOWN_COST` providers/models are ALWAYS blocked from automatic routing.
 * 3. OpenRouter models MUST end with `:free`.
 * 4. Multi-model and multi-provider fallback tries other eligible verified-free models/providers
 *    when a model or provider fails, capped at [MAX_ROUTING_ATTEMPTS] to prevent endless retries.
 * 5. Never falls back to any paid or unverified model.
 * 6. Never selects a model for an unimplemented capability (Vision, Tools).
 */
class AiRoutingEngine(
    private val adapterRegistry: ProviderAdapterRegistry,
    private val apiKeyManager: ApiKeyManager,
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
        preferredModelId: String? = null
    ): List<RoutingCandidate> {
        if (!apiKeyManager.isSecureStorageAvailable()) return emptyList()
        // Reject unimplemented capabilities immediately so routing never pretends they work
        if (request.requireVision || request.requireTools) return emptyList()

        val eligibleProviders = providers
            .filter { isProviderEligibleForZeroCost(it) }
            .sortedWith(
                compareByDescending<AiProviderEntity> { it.id == preferredProviderId }
                    .thenBy { it.priorityOrder }
                    .thenBy { it.displayName }
            )

        val candidates = mutableListOf<RoutingCandidate>()

        for (provider in eligibleProviders) {
            val providerKeys = keys.filter {
                it.providerId == provider.id &&
                    it.isEnabled &&
                    apiKeyManager.hasKey(it.id)
            }
            if (providerKeys.isEmpty()) continue

            val verifiedFreeModels = models
                .filter { it.providerId == provider.id && it.isEnabled }
                .mapNotNull { model ->
                    val eval = FreeCostPolicyValidator.evaluate(provider, model)
                    if (!eval.eligibleForAutoRouting) null else model to eval.classification
                }
                .filter { (model, _) ->
                    (!request.requireJsonMode || model.supportsJsonMode) &&
                        (!request.requireVision || model.supportsVision) &&
                        (!request.requireTools || model.supportsTools)
                }
                .sortedWith(
                    compareByDescending<Pair<AiModelEntity, CostClassification>> { (m, _) ->
                        provider.id == preferredProviderId && m.modelId == preferredModelId
                    }
                        .thenByDescending { (m, _) -> m.isDefault }
                        .thenBy { (m, _) -> m.displayName }
                )

            if (verifiedFreeModels.isEmpty()) continue

            // Add multi-model + multi-key verified-free candidates for safe fallback
            for ((model, classification) in verifiedFreeModels) {
                for (key in providerKeys) {
                    candidates += RoutingCandidate(
                        provider = provider,
                        key = key,
                        model = model,
                        costClassification = classification
                    )
                }
            }
        }

        return candidates.take(maxAttempts)
    }

    suspend fun routeAndExecute(
        providers: List<AiProviderEntity>,
        keys: List<AiApiKeyEntity>,
        models: List<AiModelEntity>,
        request: AiRequest,
        preferredProviderId: String? = null,
        preferredModelId: String? = null
    ): AiRoutingOutcome {
        if (!apiKeyManager.isSecureStorageAvailable()) {
            return AiRoutingOutcome.Failure(
                errorKey = "err_secure_storage_unavailable",
                detailMessage = "Encrypted API key storage is unavailable on this device. Cannot read API keys safely."
            )
        }

        if (request.requireVision || request.requireTools) {
            return AiRoutingOutcome.Failure(
                errorKey = "ai_capability_unsupported",
                detailMessage = "Requested capability (Vision or Tools) is not implemented in GYAMA."
            )
        }

        val candidates = buildCandidates(
            providers = providers,
            keys = keys,
            models = models,
            request = request,
            preferredProviderId = preferredProviderId,
            preferredModelId = preferredModelId
        )

        if (candidates.isEmpty()) {
            return AiRoutingOutcome.Failure(
                errorKey = "ai_no_ready_provider",
                detailMessage = "No enabled, verified-free AI provider/model with a stored encrypted API key is available. Paid and unknown-cost models are blocked by Zero-Cost Policy."
            )
        }

        val failures = mutableListOf<RoutingAttemptFailure>()
        val skippedInvalidKeys = mutableSetOf<String>()
        val skippedRateLimitedProviders = mutableSetOf<String>()

        for (candidate in candidates) {
            // Avoid wasting calls on a key that already returned 401/403 or a provider that is rate-limited
            if (candidate.key.id in skippedInvalidKeys) continue
            if (candidate.provider.id in skippedRateLimitedProviders) continue

            // Re-verify zero-cost invariant right before network execution
            val costCheck = FreeCostPolicyValidator.evaluate(candidate.provider, candidate.model)
            if (!costCheck.eligibleForAutoRouting) continue

            val secret = apiKeyManager.getSecretForTransport(candidate.key.id) ?: continue
            val adapter = adapterRegistry.adapterFor(candidate.provider.apiFormat)
            val result = adapter.sendChat(
                provider = candidate.provider,
                apiKey = secret,
                modelId = candidate.model.modelId,
                request = request
            )
            if (result.isSuccess) {
                return AiRoutingOutcome.Success(
                    response = result.getOrThrow(),
                    usedProvider = candidate.provider,
                    usedKey = candidate.key,
                    usedModel = candidate.model,
                    costClassification = candidate.costClassification,
                    failedAttempts = failures
                )
            } else {
                val ex = result.exceptionOrNull()
                val aiEx = ex as? AiProviderException
                val status = aiEx?.healthStatus ?: ProviderHealthStatus.NETWORK_ERROR
                if (status == ProviderHealthStatus.INVALID_KEY) {
                    skippedInvalidKeys += candidate.key.id
                } else if (status == ProviderHealthStatus.RATE_LIMITED || status == ProviderHealthStatus.QUOTA_EXHAUSTED) {
                    skippedRateLimitedProviders += candidate.provider.id
                }
                failures += RoutingAttemptFailure(
                    providerId = candidate.provider.id,
                    providerName = candidate.provider.displayName,
                    keyId = candidate.key.id,
                    modelId = candidate.model.modelId,
                    status = status,
                    reason = ApiKeyManager.redactSecrets(ex?.message ?: "Unknown provider error", secret),
                    quotaHeader = aiEx?.quotaHeader
                )
            }
        }

        val summary = failures.joinToString(" | ") { "${it.providerName} (${it.modelId}): ${it.reason}" }
        return AiRoutingOutcome.Failure(
            errorKey = "ai_all_providers_failed",
            detailMessage = summary.ifBlank { "All eligible verified-free AI models failed or reached free quotas. No paid fallback was attempted." },
            failedAttempts = failures
        )
    }

    companion object {
        const val MAX_ROUTING_ATTEMPTS = 6
    }
}
