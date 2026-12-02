package com.gyama.app.core.ai

import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity

data class RoutingCandidate(
    val provider: AiProviderEntity,
    val key: AiApiKeyEntity,
    val model: AiModelEntity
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
        val failedAttempts: List<RoutingAttemptFailure> = emptyList()
    ) : AiRoutingOutcome

    data class Failure(
        val errorKey: String,
        val detailMessage: String,
        val failedAttempts: List<RoutingAttemptFailure> = emptyList()
    ) : AiRoutingOutcome
}

/**
 * Zero-Cost Multi-Provider Routing & Automatic Fallback Engine.
 *
 * Strict Zero-Cost Policy:
 * - Never routes to PAID_ONLY providers.
 * - Never routes to UNKNOWN cost custom providers unless explicitly approved by the Founder.
 * - Skips disabled, paused, or protocol-unsupported providers.
 * - Automatically falls back across multiple API keys and priority-ordered providers on
 *   rate limits (429), quota exhaustion, invalid keys, or transient errors.
 */
class AiRoutingEngine(
    private val adapterRegistry: ProviderAdapterRegistry,
    private val apiKeyManager: ApiKeyManager
) {

    fun isProviderEligibleForZeroCost(provider: AiProviderEntity): Boolean {
        if (!provider.isEnabled || provider.isManuallyPaused) return false
        if (!ProviderSecurityValidator.isProtocolSupportedForExecution(provider.apiFormat)) return false
        return when (provider.freeTierStatus) {
            FreeTierStatus.FREE_VERIFIED,
            FreeTierStatus.FREE_LIMITED -> true
            FreeTierStatus.UNKNOWN -> provider.allowUnknownCostApproval
            FreeTierStatus.PAID_ONLY,
            FreeTierStatus.DISABLED,
            FreeTierStatus.QUOTA_EXHAUSTED,
            FreeTierStatus.PROVIDER_UNAVAILABLE -> false
        }
    }

    fun buildCandidates(
        providers: List<AiProviderEntity>,
        keys: List<AiApiKeyEntity>,
        models: List<AiModelEntity>,
        request: AiRequest,
        preferredProviderId: String? = null,
        preferredModelId: String? = null
    ): List<RoutingCandidate> {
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

            val providerModels = models
                .filter { it.providerId == provider.id && it.isEnabled }
                .filter { model ->
                    (!request.requireJsonMode || model.supportsJsonMode) &&
                        (!request.requireVision || model.supportsVision) &&
                        (!request.requireTools || model.supportsTools)
                }
                .sortedWith(
                    compareByDescending<AiModelEntity> {
                        provider.id == preferredProviderId && it.modelId == preferredModelId
                    }
                        .thenByDescending { it.isDefault }
                        .thenByDescending { it.isFreeVerified }
                        .thenBy { it.displayName }
                )

            val selectedModel = providerModels.firstOrNull() ?: continue
            for (key in providerKeys) {
                candidates += RoutingCandidate(
                    provider = provider,
                    key = key,
                    model = selectedModel
                )
            }
        }

        return candidates
    }

    suspend fun routeAndExecute(
        providers: List<AiProviderEntity>,
        keys: List<AiApiKeyEntity>,
        models: List<AiModelEntity>,
        request: AiRequest,
        preferredProviderId: String? = null,
        preferredModelId: String? = null
    ): AiRoutingOutcome {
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
                detailMessage = "No enabled free-tier AI provider with an active API key and model is configured."
            )
        }

        val failures = mutableListOf<RoutingAttemptFailure>()

        for (candidate in candidates) {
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
                    failedAttempts = failures
                )
            } else {
                val ex = result.exceptionOrNull()
                val aiEx = ex as? AiProviderException
                failures += RoutingAttemptFailure(
                    providerId = candidate.provider.id,
                    providerName = candidate.provider.displayName,
                    keyId = candidate.key.id,
                    modelId = candidate.model.modelId,
                    status = aiEx?.healthStatus ?: ProviderHealthStatus.NETWORK_ERROR,
                    reason = ex?.message ?: "Unknown provider error",
                    quotaHeader = aiEx?.quotaHeader
                )
            }
        }

        val summary = failures.joinToString(" | ") { "${it.providerName} (${it.modelId}): ${it.reason}" }
        return AiRoutingOutcome.Failure(
            errorKey = "ai_all_providers_failed",
            detailMessage = summary.ifBlank { "All configured AI providers failed." },
            failedAttempts = failures
        )
    }
}
