package com.gyama.app.core.ai

import com.gyama.app.data.local.entity.AiEntitlementEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.AiQuotaUsageEntity
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

enum class ApiFormat {
    OPENAI_COMPATIBLE,
    GEMINI_COMPATIBLE,
    ANTHROPIC_COMPATIBLE,
    CUSTOM_ADAPTER
}

enum class AuthType {
    BEARER_TOKEN,
    GEMINI_API_KEY_HEADER,
    CUSTOM_HEADER
}

enum class FreeTierStatus {
    FREE_VERIFIED,
    FREE_LIMITED,
    PAID_ONLY,
    UNKNOWN,
    DISABLED,
    QUOTA_EXHAUSTED,
    PROVIDER_UNAVAILABLE
}

enum class CostClassification {
    FREE_VERIFIED,
    FREE_LIMITED,
    UNKNOWN_COST,
    PAID_ONLY
}

enum class ModelAvailabilityStatus {
    READY_FREE_QUOTA,
    READY_SUBSCRIPTION,
    READY_CREDITS,
    PAID_APPROVAL_REQUIRED,
    UNKNOWN_CHECKING,
    UNAVAILABLE,
    INVALID_KEY,
    RATE_LIMITED,
    UNSUPPORTED_CAPABILITY
}

enum class ModelIntelligenceState {
    ACTIVE,
    CHECKING,
    BLOCKED,
    TEMPORARILY_UNAVAILABLE,
    RATE_LIMITED,
    INVALID_CREDENTIALS,
    UNKNOWN_COST,
    QUOTA_NOT_EXPOSED,
    UNSUPPORTED_CAPABILITY,
    PAID_APPROVAL_REQUIRED
}

enum class QuotaSourceType {
    DOCUMENTED_LIMIT,
    ACCOUNT_VERIFIED_LIMIT,
    LIVE_REMAINING_QUOTA,
    ESTIMATED_USAGE,
    NOT_EXPOSED,
    UNKNOWN
}

enum class EntitlementPlanType {
    FREE_PLAN,
    PRO_DEVELOPER_PLAN,
    SUBSCRIPTION,
    PROMOTIONAL_CREDITS,
    PREPAID_CREDITS,
    ORGANIZATION_PLAN,
    OTHER
}

enum class EntitlementVerificationStatus {
    API_VERIFIED,
    USER_DECLARED_NOT_VERIFIED,
    EXPIRED,
    REVOKED
}

enum class FreeTierAvailability {
    VERIFIED_FREE,
    LIMITED_FREE_QUOTA,
    PAID_ONLY_PUBLIC,
    UNKNOWN
}

enum class PaidUsageAuthorizationState {
    DISABLED,
    ENABLED_WITH_CAP,
    CAP_REACHED,
    PROVIDER_NO_HARD_CAP_BLOCKED
}

enum class ProviderHealthStatus {
    CONNECTED,
    NOT_CONNECTED,
    INVALID_KEY,
    MODEL_UNAVAILABLE,
    NETWORK_ERROR,
    RATE_LIMITED,
    QUOTA_EXHAUSTED,
    UNKNOWN_STATUS
}

enum class ConnectionCheckStage {
    CONFIG_VALID,
    API_REACHABLE,
    CREDENTIALS_ACCEPTED,
    MODELS_DISCOVERED,
    INFERENCE_VERIFIED,
    FAILED
}

enum class AiTaskType {
    GENERAL_CHAT,
    PROJECT_PLANNING,
    REQUIREMENTS_DRAFTING,
    SUMMARIZATION,
    MARATHI_ASSISTANCE
}

data class AiChatMessagePayload(
    val role: String, // "user" or "assistant"
    val content: String
)

data class AiRequest(
    val prompt: String,
    val history: List<AiChatMessagePayload> = emptyList(),
    val taskType: AiTaskType = AiTaskType.GENERAL_CHAT,
    val requireJsonMode: Boolean = false,
    val requireVision: Boolean = false,
    val requireTools: Boolean = false,
    val requireStreaming: Boolean = false,
    val requireAudio: Boolean = false,
    val requireEmbeddings: Boolean = false,
    val requireReasoning: Boolean = false,
    val allowBillableExecution: Boolean = false,
    val maxTokens: Int = 1024,
    val inlineSystemPrompt: Boolean = false,
    val excludedModelIds: Set<String> = emptySet()
)

data class ParsedRateLimitHeaders(
    val limitRequests: Int? = null,
    val remainingRequests: Int? = null,
    val resetRequestsRaw: String? = null,
    val limitTokens: Long? = null,
    val remainingTokens: Long? = null,
    val resetTokensRaw: String? = null,
    val retryAfterSeconds: Long? = null,
    val resetAtMillis: Long? = null,
    val summaryText: String? = null
)

data class AiResponse(
    val text: String,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val totalTokens: Int? = null,
    val providerQuotaHeader: String? = null,
    val parsedQuota: ParsedRateLimitHeaders? = null,
    val latencyMs: Long? = null,
    val systemInstructionSupported: Boolean = true
)

/**
 * Compact self-reported capability profile captured during the free registration probe
 * or on-demand "Ask Model Details" inspection. Always displayed distinctly from
 * authoritative API pricing & live quota headers.
 */
data class ModelRegistrationProfile(
    val selfReportedName: String = "",
    val bestFor: String = "",
    val marathiSupported: Boolean? = null,
    val note: String = "",
    val systemInstructionSupported: Boolean = true,
    val rawReply: String = "",
    val verifiedAtMillis: Long? = null
)

/**
 * Encodes/decodes [ModelRegistrationProfile] and credential-key binding metadata
 * inside AiModelEntity.capabilityTestSummary so existing Room v4 databases need zero schema migration.
 */
object ModelRegistrationProfileCodec {
    private const val PREFIX = "GYAMA_PROFILE_V1"
    private const val KEY_CTX_PREFIX = "[KEYCTX:"
    private val KEY_CTX_REGEX = Regex("""\s*\[KEYCTX:([^\]]*)\]""")
    const val DEFAULT_OWNER_NAME = "Kalpesh (Owner)"
    private const val OWNER_ACCEPT_PREFIX = "[OWNER_ACCEPT:"
    private val OWNER_ACCEPT_REGEX = Regex("""\s*\[OWNER_ACCEPT:([^\]]*)\]""")

    private fun sanitize(value: String, maxLen: Int): String =
        value.replace("|", "/")
            .replace("\n", " ")
            .replace("\r", " ")
            .replace("=", ":")
            .replace("[KEYCTX:", "")
            .replace("[OWNER_ACCEPT:", "")
            .trim()
            .take(maxLen)

    private fun sanitizeKeyId(keyId: String): String =
        keyId.replace("|", "")
            .replace(",", "")
            .replace(";", "")
            .replace("=", "")
            .replace("[", "")
            .replace("]", "")
            .trim()

    fun stripKeyContext(summary: String): String =
        summary.replace(KEY_CTX_REGEX, "")
            .replace(OWNER_ACCEPT_REGEX, "")
            .trim()

    fun ownerAcceptedBy(summary: String): String? {
        val match = OWNER_ACCEPT_REGEX.find(summary) ?: return null
        val owner = match.groupValues.getOrNull(1)?.trim().orEmpty()
        return owner.ifBlank { DEFAULT_OWNER_NAME }
    }

    fun isOwnerAccepted(summary: String): Boolean = ownerAcceptedBy(summary) != null

    fun withOwnerAcceptance(
        existingSummary: String,
        accepted: Boolean,
        ownerName: String = DEFAULT_OWNER_NAME
    ): String {
        val withoutOwner = existingSummary.replace(OWNER_ACCEPT_REGEX, "").trim()
        if (!accepted) return withoutOwner
        val cleanOwner = ownerName.replace("[", "").replace("]", "").trim().ifBlank { DEFAULT_OWNER_NAME }
        val tag = "${OWNER_ACCEPT_PREFIX}$cleanOwner]"
        return if (withoutOwner.isEmpty()) tag else "$withoutOwner $tag"
    }

    fun discoveredKeyIds(summary: String): Set<String> {
        val match = KEY_CTX_REGEX.find(summary) ?: return emptySet()
        val body = match.groupValues.getOrNull(1).orEmpty()
        val dPart = body.split(";")
            .firstOrNull { it.startsWith("d=") }
            ?.removePrefix("d=")
            .orEmpty()
        if (dPart.isBlank()) return emptySet()
        return dPart.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun verifiedKeyId(summary: String): String? {
        val match = KEY_CTX_REGEX.find(summary) ?: return null
        val body = match.groupValues.getOrNull(1).orEmpty()
        return body.split(";")
            .firstOrNull { it.startsWith("v=") }
            ?.removePrefix("v=")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun attachKeyContext(
        summary: String,
        discoveredKeys: Set<String>,
        verifiedKey: String?
    ): String {
        val existingOwner = ownerAcceptedBy(summary)
        val cleanBase = stripKeyContext(summary)
        val cleanD = discoveredKeys.map(::sanitizeKeyId).filter { it.isNotEmpty() }.toSortedSet()
        val cleanV = verifiedKey?.let(::sanitizeKeyId)?.takeIf { it.isNotEmpty() }
        val baseWithKey = if (cleanD.isEmpty() && cleanV == null) {
            cleanBase
        } else {
            val ctxParts = buildList {
                if (cleanD.isNotEmpty()) add("d=${cleanD.joinToString(",")}")
                if (cleanV != null) add("v=$cleanV")
            }
            val tag = "${KEY_CTX_PREFIX}${ctxParts.joinToString(";")}]"
            if (cleanBase.isEmpty()) tag else "$cleanBase $tag"
        }
        return if (existingOwner != null) {
            withOwnerAcceptance(baseWithKey, accepted = true, ownerName = existingOwner)
        } else {
            baseWithKey
        }
    }

    fun withDiscoveredKey(existingSummary: String, keyId: String): String {
        val cleanId = sanitizeKeyId(keyId)
        val existingKeys = discoveredKeyIds(existingSummary)
        val updatedKeys = if (cleanId.isNotEmpty()) existingKeys + cleanId else existingKeys
        return attachKeyContext(existingSummary, updatedKeys, verifiedKeyId(existingSummary))
    }

    fun withVerifiedKey(existingSummary: String, keyId: String): String {
        val cleanId = sanitizeKeyId(keyId)
        val existingKeys = discoveredKeyIds(existingSummary)
        val updatedKeys = if (cleanId.isNotEmpty()) existingKeys + cleanId else existingKeys
        return attachKeyContext(existingSummary, updatedKeys, cleanId.ifEmpty { null })
    }

    fun withoutKeyContext(existingSummary: String, removedKeyId: String): Pair<String, Set<String>> {
        val cleanId = sanitizeKeyId(removedKeyId)
        val remainingKeys = discoveredKeyIds(existingSummary) - cleanId
        val nextVerified = verifiedKeyId(existingSummary)?.takeIf { it != cleanId }
        return attachKeyContext(existingSummary, remainingKeys, nextVerified) to remainingKeys
    }

    fun preserveKeyContext(newBaseSummary: String, existingSummary: String): String =
        attachKeyContext(newBaseSummary, discoveredKeyIds(existingSummary), verifiedKeyId(existingSummary))

    fun encode(profile: ModelRegistrationProfile): String {
        val parts = mutableListOf(
            PREFIX,
            "sys=${if (profile.systemInstructionSupported) "1" else "0"}"
        )
        if (profile.selfReportedName.isNotBlank()) {
            parts += "name=${sanitize(profile.selfReportedName, 48)}"
        }
        if (profile.bestFor.isNotBlank()) {
            parts += "best=${sanitize(profile.bestFor, 64)}"
        }
        profile.marathiSupported?.let { mr ->
            parts += "mr=${if (mr) "1" else "0"}"
        }
        if (profile.note.isNotBlank()) {
            parts += "note=${sanitize(profile.note, 110)}"
        }
        profile.verifiedAtMillis?.let { ts ->
            parts += "ts=$ts"
        }
        return parts.joinToString("|")
    }

    fun encodePreservingKeyContext(profile: ModelRegistrationProfile, existingSummary: String): String =
        preserveKeyContext(encode(profile), existingSummary)

    fun decode(summary: String): ModelRegistrationProfile? {
        val stripped = stripKeyContext(summary)
        if (!stripped.startsWith(PREFIX)) return null
        val fields = stripped.split("|").drop(1).mapNotNull { token ->
            val idx = token.indexOf('=')
            if (idx <= 0) null else token.substring(0, idx) to token.substring(idx + 1)
        }.toMap()
        return ModelRegistrationProfile(
            selfReportedName = fields["name"].orEmpty(),
            bestFor = fields["best"].orEmpty(),
            marathiSupported = when (fields["mr"]) {
                "1" -> true
                "0" -> false
                else -> null
            },
            note = fields["note"].orEmpty(),
            systemInstructionSupported = fields["sys"] != "0",
            verifiedAtMillis = fields["ts"]?.toLongOrNull()
        )
    }

    fun requiresInlineSystemPrompt(summary: String): Boolean {
        val stripped = stripKeyContext(summary)
        if (stripped.isBlank()) return false
        if (stripped.contains("[SYS:INLINE]")) return true
        val decoded = decode(stripped)
        return decoded != null && !decoded.systemInstructionSupported
    }

    fun withSystemInstructionSupported(existingSummary: String, supported: Boolean): String {
        val stripped = stripKeyContext(existingSummary)
        val current = decode(stripped) ?: ModelRegistrationProfile(
            note = stripped.take(100)
        )
        return preserveKeyContext(encode(current.copy(systemInstructionSupported = supported)), existingSummary)
    }

    fun formatCompactLine(profile: ModelRegistrationProfile): String {
        val bits = mutableListOf<String>()
        if (profile.bestFor.isNotBlank()) bits += profile.bestFor
        when (profile.marathiSupported) {
            true -> bits += "Marathi: OK"
            false -> bits += "Marathi: Limited"
            null -> Unit
        }
        if (!profile.systemInstructionSupported) {
            bits += "Inline Sys"
        }
        if (bits.isEmpty() && profile.note.isNotBlank()) {
            bits += profile.note
        }
        return bits.joinToString(" · ")
    }
}

enum class OnboardingStage {
    VALIDATING_KEY,
    DISCOVERING_MODELS,
    PROBING_FREE_MODELS,
    SORTING_RESULTS,
    COMPLETED,
    FAILED
}

data class OnboardingProgressState(
    val stage: OnboardingStage,
    val providerName: String = "",
    val totalCandidates: Int = 0,
    val checkedCount: Int = 0,
    val passedCount: Int = 0,
    val failedCount: Int = 0,
    val currentModelId: String = "",
    val statusNote: String = ""
)

enum class ModelErrorBucket {
    MODEL_RETIRED,
    MODEL_ACCESS_DENIED,
    RATE_LIMIT_429,
    UNSUPPORTED_FORMAT,
    INVALID_CREDENTIALS,
    NON_CHAT,
    PROVIDER_OUTAGE,
    PAID_APPROVAL_REQUIRED,
    OTHER_ERROR
}

object ModelErrorBucketClassifier {
    fun classify(model: AiModelEntity, eval: ModelPolicyEvaluation): ModelErrorBucket {
        val cat = model.lastErrorCategory.uppercase()
        val reason = (model.statusReason + " " + eval.explanation).lowercase()
        return when {
            !model.isChatCapable || eval.status == ModelAvailabilityStatus.UNSUPPORTED_CAPABILITY ||
                model.accountAccessStatus.equals("NON_CHAT", ignoreCase = true) -> ModelErrorBucket.NON_CHAT
            cat == "MODEL_ACCESS_DENIED" -> ModelErrorBucket.MODEL_ACCESS_DENIED
            cat == "MODEL_RETIRED" || cat == "MODEL_UNAVAILABLE" ||
                reason.contains("decommission") || reason.contains("retired") || reason.contains("404") -> ModelErrorBucket.MODEL_RETIRED
            cat == "AUTH_INVALID_KEY" || eval.status == ModelAvailabilityStatus.INVALID_KEY -> ModelErrorBucket.INVALID_CREDENTIALS
            cat == "RATE_LIMIT_429" || cat == "QUOTA_EXHAUSTED" || eval.status == ModelAvailabilityStatus.RATE_LIMITED -> ModelErrorBucket.RATE_LIMIT_429
            cat == "UNSUPPORTED_FORMAT" || cat == "INVALID_REQUEST" || cat == "UNSUPPORTED_CAPABILITY" ||
                cat == "CONTEXT_LENGTH_EXCEEDED" || reason.contains("developer instruction") ||
                reason.contains("system instruction") -> ModelErrorBucket.UNSUPPORTED_FORMAT
            cat == "PROVIDER_OUTAGE" || cat == "NETWORK_OR_SECURITY" ||
                eval.intelligenceState == ModelIntelligenceState.TEMPORARILY_UNAVAILABLE -> ModelErrorBucket.PROVIDER_OUTAGE
            eval.status == ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED ||
                eval.status == ModelAvailabilityStatus.UNKNOWN_CHECKING -> ModelErrorBucket.PAID_APPROVAL_REQUIRED
            else -> ModelErrorBucket.OTHER_ERROR
        }
    }
}

data class DiscoveredModel(
    val modelId: String,
    val displayName: String,
    val providerId: String = "",
    val modelFamily: String = "",
    val contextWindow: Int? = null,
    val maxOutputTokens: Int? = null,
    val inputPricePerMillionUsd: Double? = null,
    val outputPricePerMillionUsd: Double? = null,
    val isFreeTierEligible: Boolean? = null,
    val accountAccessStatus: String = "UNKNOWN",
    val supportedEndpoint: String = "",
    val supportsJsonMode: Boolean = false,
    val supportsVision: Boolean = false,
    val supportsTools: Boolean = false,
    val supportsStreaming: Boolean = false,
    val supportsAudio: Boolean = false,
    val supportsEmbeddings: Boolean = false,
    val supportsReasoning: Boolean = false,
    val isFreeVerified: Boolean = false,
    val isChatCapable: Boolean = true,
    val metadataSource: String = "PROVIDER_DISCOVERY"
)

data class HealthCheckResult(
    val status: ProviderHealthStatus,
    val message: String,
    val httpCode: Int? = null,
    val quotaHeader: String? = null,
    val stage: ConnectionCheckStage = ConnectionCheckStage.FAILED,
    val configValid: Boolean = false,
    val apiReachable: Boolean = false,
    val credentialsAccepted: Boolean = false,
    val modelDiscoverySucceeded: Boolean = false,
    val inferenceSucceeded: Boolean = false,
    val parsedQuota: ParsedRateLimitHeaders? = null,
    val accountPlanName: String? = null,
    val creditsRemainingUsd: Double? = null,
    val etag: String? = null,
    val lastModified: String? = null,
    val notModified: Boolean = false,
    val latencyMs: Long? = null,
    val systemInstructionSupported: Boolean = true,
    val registrationProfile: ModelRegistrationProfile? = null,
    val rawReplySnippet: String? = null
)

data class ProviderValidationResult(
    val isValid: Boolean,
    val errorKey: String? = null,
    val errorDetail: String? = null
)

data class FreeCostEvaluation(
    val classification: CostClassification,
    val eligibleForAutoRouting: Boolean,
    val reason: String
)

data class PublicPricingInfo(
    val inputPricePerMillionUsd: Double? = null,
    val outputPricePerMillionUsd: Double? = null,
    val isPricingKnown: Boolean = false,
    val isPubliclyZeroCost: Boolean = false
) {
    fun formatSummary(): String = when {
        isPubliclyZeroCost -> "$0 / 1M tok"
        inputPricePerMillionUsd != null && outputPricePerMillionUsd != null ->
            "$${"%.3f".format(inputPricePerMillionUsd)} in / $${"%.3f".format(outputPricePerMillionUsd)} out per 1M"
        inputPricePerMillionUsd != null ->
            "$${"%.3f".format(inputPricePerMillionUsd)} in per 1M"
        else -> "UNKNOWN"
    }
}

data class QuotaMetricValue(
    val label: String,
    val valueText: String,
    val sourceType: QuotaSourceType
)

data class QuotaSnapshot(
    val rpmLimit: QuotaMetricValue,
    val rpdLimit: QuotaMetricValue,
    val tpmLimit: QuotaMetricValue,
    val tpdLimit: QuotaMetricValue,
    val remainingRequests: QuotaMetricValue,
    val remainingTokens: QuotaMetricValue,
    val monthlyRequestLimit: QuotaMetricValue = QuotaMetricValue("Monthly Req Limit", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED),
    val monthlyTokenLimit: QuotaMetricValue = QuotaMetricValue("Monthly Token Limit", "NOT EXPOSED", QuotaSourceType.NOT_EXPOSED),
    val monthlyRequestsUsed: Int = 0,
    val monthlyTokensUsed: Long = 0L,
    val resetAtMillis: Long? = null,
    val isExhausted: Boolean = false,
    val isRateLimited: Boolean = false
)

data class ModelPolicyEvaluation(
    val status: ModelAvailabilityStatus,
    val legacyCostClassification: CostClassification,
    val eligibleForAutoRouting: Boolean,
    val requiresExplicitPaidApproval: Boolean,
    val isBillable: Boolean,
    val publicPricing: PublicPricingInfo,
    val freeTierAvailability: FreeTierAvailability,
    val matchedEntitlement: AiEntitlementEntity?,
    val subscriptionCovered: Boolean,
    val creditCovered: Boolean,
    val creditBalanceUsd: Double?,
    val estimatedRequestCostUsd: Double?,
    val paidUsageAuthorization: PaidUsageAuthorizationState,
    val remainingQuotaSummary: String,
    val explanation: String,
    val intelligenceState: ModelIntelligenceState = ModelIntelligenceState.CHECKING,
    val inferenceVerified: Boolean = false,
    val retryEligible: Boolean = true,
    val quotaExposed: Boolean = false,
    val lastCheckedAt: Long? = null,
    val lastSuccessfulInferenceAt: Long? = null,
    val lastErrorCategory: String = "",
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val avgLatencyMs: Long? = null,
    val ownerAcceptedBy: String? = null
)

data class ProviderIdentificationCandidate(
    val providerId: String,
    val displayName: String,
    val confidence: String, // "HIGH", "MEDIUM", "LOW"
    val reason: String
)

/**
 * Identifies candidate providers from an API key prefix/pattern without logging or leaking secrets.
 */
object ProviderIdentifier {
    fun identifyFromApiKey(rawSecret: String): List<ProviderIdentificationCandidate> {
        val trimmed = rawSecret.trim()
        if (trimmed.isEmpty()) return emptyList()

        return when {
            trimmed.startsWith("AIza") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "google_gemini",
                    displayName = "Google Gemini (AI Studio)",
                    confidence = "HIGH",
                    reason = "Matches Google API key prefix (AIza...)."
                )
            )
            trimmed.startsWith("gsk_") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "groq",
                    displayName = "Groq Cloud",
                    confidence = "HIGH",
                    reason = "Matches Groq API key prefix (gsk_...)."
                )
            )
            trimmed.startsWith("csk-") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "cerebras",
                    displayName = "Cerebras Inference",
                    confidence = "HIGH",
                    reason = "Matches Cerebras API key prefix (csk-...)."
                )
            )
            trimmed.startsWith("sk-or-") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "openrouter_free",
                    displayName = "OpenRouter",
                    confidence = "HIGH",
                    reason = "Matches OpenRouter API key prefix (sk-or-...)."
                )
            )
            trimmed.startsWith("sk-ant-") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "anthropic",
                    displayName = "Anthropic Claude",
                    confidence = "HIGH",
                    reason = "Matches Anthropic API key prefix (sk-ant-...)."
                )
            )
            trimmed.startsWith("github_pat_") || trimmed.startsWith("ghp_") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "github_models",
                    displayName = "GitHub Models (Free Tier)",
                    confidence = "HIGH",
                    reason = "Matches GitHub Personal Access Token prefix."
                )
            )
            trimmed.startsWith("hf_") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "huggingface",
                    displayName = "Hugging Face Inference",
                    confidence = "HIGH",
                    reason = "Matches Hugging Face token prefix (hf_...)."
                )
            )
            trimmed.startsWith("nvapi-") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "nvidia_nim",
                    displayName = "NVIDIA NIM",
                    confidence = "HIGH",
                    reason = "Matches NVIDIA NIM key prefix (nvapi-...)."
                )
            )
            trimmed.startsWith("fw_") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "together",
                    displayName = "Together AI",
                    confidence = "LOW",
                    reason = "Matches generic token format; verify endpoint."
                )
            )
            trimmed.startsWith("sk-proj-") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "openai",
                    displayName = "OpenAI",
                    confidence = "HIGH",
                    reason = "Matches OpenAI project key prefix (sk-proj-...)."
                )
            )
            trimmed.startsWith("sk-") -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "openai",
                    displayName = "OpenAI",
                    confidence = "MEDIUM",
                    reason = "Matches sk-... format (OpenAI or DeepSeek)."
                ),
                ProviderIdentificationCandidate(
                    providerId = "deepseek",
                    displayName = "DeepSeek",
                    confidence = "MEDIUM",
                    reason = "DeepSeek keys also use sk-... prefix."
                )
            )
            else -> listOf(
                ProviderIdentificationCandidate(
                    providerId = "mistral_free",
                    displayName = "Mistral AI",
                    confidence = "LOW",
                    reason = "Unprefixed key; Mistral, SambaNova, and Together use unprefixed keys."
                ),
                ProviderIdentificationCandidate(
                    providerId = "sambanova",
                    displayName = "SambaNova Cloud",
                    confidence = "LOW",
                    reason = "Unprefixed key candidate."
                ),
                ProviderIdentificationCandidate(
                    providerId = "together",
                    displayName = "Together AI",
                    confidence = "LOW",
                    reason = "Unprefixed key candidate."
                )
            )
        }
    }
}

interface DnsResolver {
    fun resolveAll(host: String): List<InetAddress>
}

object SystemDnsResolver : DnsResolver {
    override fun resolveAll(host: String): List<InetAddress> =
        InetAddress.getAllByName(host).toList()
}

/**
 * Strict Zero-Cost Policy Validator (preserved for backward compatibility and strict free-tier guards).
 */
object FreeCostPolicyValidator {

    private val VERIFIED_FREE_EXACT_BY_PROVIDER: Map<String, Set<String>> = mapOf(
        "google_gemini" to setOf(
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
            "gemini-2.5-pro",
            "gemini-2.0-flash",
            "gemini-2.0-flash-lite",
            "gemini-1.5-flash",
            "gemini-1.5-flash-8b"
        ),
        "groq" to setOf(
            "llama-3.3-70b-versatile",
            "llama-3.1-8b-instant",
            "gemma2-9b-it",
            "mixtral-8x7b-32768",
            "qwen-qwq-32b",
            "qwen/qwen3-32b",
            "openai/gpt-oss-120b",
            "openai/gpt-oss-20b",
            "gpt-oss-120b",
            "gpt-oss-20b",
            "moonshotai/kimi-k2-instruct"
        ),
        "cerebras" to setOf(
            "llama-3.3-70b",
            "llama3.1-8b",
            "qwen-3-32b",
            "gpt-oss-120b",
            "openai/gpt-oss-120b"
        ),
        "mistral_free" to setOf(
            "mistral-small-latest",
            "open-mistral-nemo"
        ),
        "github_models" to setOf(
            "gpt-4o-mini",
            "llama-3.3-70b-instruct",
            "phi-4"
        ),
        "nvidia_nim" to setOf(
            "meta/llama-3.3-70b-instruct",
            "qwen/qwen2.5-coder-32b-instruct",
            "openai/gpt-oss-120b",
            "openai/gpt-oss-20b"
        ),
        "sambanova" to setOf(
            "meta-llama-3.3-70b-instruct",
            "meta-llama-3.1-8b-instruct",
            "gpt-oss-120b"
        ),
        "huggingface" to setOf(
            "meta-llama/llama-3.3-70b-instruct",
            "qwen/qwen2.5-72b-instruct",
            "openai/gpt-oss-120b",
            "openai/gpt-oss-20b"
        )
    )

    private val VERIFIED_FREE_PREFIXES_BY_PROVIDER: Map<String, List<String>> = mapOf(
        "google_gemini" to listOf("gemma-3-", "gemini-2.0-flash", "gemini-2.5-flash"),
        "groq" to listOf("deepseek-r1-distill-", "meta-llama/llama-4-", "openai/gpt-oss-", "gpt-oss-"),
        "cerebras" to listOf("gpt-oss-", "qwen-3-"),
        "nvidia_nim" to listOf("openai/gpt-oss-")
    )

    fun isOpenRouterProvider(providerId: String, baseUrl: String): Boolean =
        providerId.equals("openrouter_free", ignoreCase = true) ||
            baseUrl.lowercase().contains("openrouter.ai")

    fun isKnownVerifiedFreeModel(
        providerId: String,
        baseUrl: String,
        modelId: String,
        isBuiltIn: Boolean = true
    ): Boolean {
        val cleanId = modelId.trim().removePrefix("models/").lowercase()
        if (cleanId.isEmpty()) return false

        if (isOpenRouterProvider(providerId, baseUrl)) {
            return cleanId.endsWith(":free")
        }

        if (!isBuiltIn) return false

        val exactMatches = VERIFIED_FREE_EXACT_BY_PROVIDER[providerId].orEmpty()
        if (cleanId in exactMatches) return true

        val prefixes = VERIFIED_FREE_PREFIXES_BY_PROVIDER[providerId].orEmpty()
        return prefixes.any { cleanId.startsWith(it) }
    }

    fun evaluate(provider: AiProviderEntity, model: AiModelEntity): FreeCostEvaluation {
        if (provider.freeTierStatus == FreeTierStatus.PAID_ONLY) {
            return FreeCostEvaluation(
                classification = CostClassification.PAID_ONLY,
                eligibleForAutoRouting = false,
                reason = "Provider ${provider.displayName} is classified as PAID_ONLY and blocked by Zero-Cost Policy."
            )
        }

        if (isOpenRouterProvider(provider.id, provider.baseUrl)) {
            val endsWithFree = model.modelId.trim().lowercase().endsWith(":free")
            if (!endsWithFree) {
                return FreeCostEvaluation(
                    classification = CostClassification.PAID_ONLY,
                    eligibleForAutoRouting = false,
                    reason = "OpenRouter model '${model.modelId}' does not have the ':free' identifier and is blocked."
                )
            }
        }

        if (provider.freeTierStatus != FreeTierStatus.FREE_VERIFIED &&
            provider.freeTierStatus != FreeTierStatus.FREE_LIMITED
        ) {
            return FreeCostEvaluation(
                classification = CostClassification.UNKNOWN_COST,
                eligibleForAutoRouting = false,
                reason = "Provider ${provider.displayName} has status ${provider.freeTierStatus.name}; unknown-cost providers are blocked by default."
            )
        }

        if (!model.isFreeVerified) {
            return FreeCostEvaluation(
                classification = CostClassification.UNKNOWN_COST,
                eligibleForAutoRouting = false,
                reason = "Model '${model.modelId}' is not verified free (isFreeVerified=false) and cannot be auto-routed."
            )
        }

        if (!isKnownVerifiedFreeModel(provider.id, provider.baseUrl, model.modelId, provider.isBuiltIn)) {
            return FreeCostEvaluation(
                classification = CostClassification.UNKNOWN_COST,
                eligibleForAutoRouting = false,
                reason = "Model '${model.modelId}' could not be verified as strictly zero-cost for ${provider.displayName}."
            )
        }

        val classification = if (provider.freeTierStatus == FreeTierStatus.FREE_VERIFIED) {
            CostClassification.FREE_VERIFIED
        } else {
            CostClassification.FREE_LIMITED
        }

        return FreeCostEvaluation(
            classification = classification,
            eligibleForAutoRouting = true,
            reason = "Verified free model (${classification.name})."
        )
    }
}

/**
 * Universal Model & Account Entitlement Policy Engine.
 * Evaluates actual provider/account entitlement, free quota, subscription coverage,
 * credit balance, rate-limit cooldowns, and explicit paid authorization independently.
 */
object ModelPolicyEngine {

    fun evaluateModel(
        provider: AiProviderEntity,
        model: AiModelEntity,
        entitlements: List<AiEntitlementEntity> = emptyList(),
        usageRecords: List<AiQuotaUsageEntity> = emptyList(),
        hasValidKey: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): ModelPolicyEvaluation {
        val publicPricing = PublicPricingInfo(
            inputPricePerMillionUsd = model.inputPricePerMillionUsd,
            outputPricePerMillionUsd = model.outputPricePerMillionUsd,
            isPricingKnown = model.inputPricePerMillionUsd != null || model.outputPricePerMillionUsd != null,
            isPubliclyZeroCost = (model.inputPricePerMillionUsd == 0.0 && (model.outputPricePerMillionUsd ?: 0.0) == 0.0) ||
                FreeCostPolicyValidator.isKnownVerifiedFreeModel(provider.id, provider.baseUrl, model.modelId, provider.isBuiltIn)
        )

        val freeTierAvail = when {
            FreeCostPolicyValidator.isOpenRouterProvider(provider.id, provider.baseUrl) &&
                !model.modelId.trim().lowercase().endsWith(":free") -> FreeTierAvailability.PAID_ONLY_PUBLIC
            provider.freeTierStatus == FreeTierStatus.PAID_ONLY && model.freeTierEligible != true ->
                FreeTierAvailability.PAID_ONLY_PUBLIC
            model.freeTierEligible == true ||
                FreeCostPolicyValidator.isKnownVerifiedFreeModel(provider.id, provider.baseUrl, model.modelId, provider.isBuiltIn) ->
                if (provider.freeTierStatus == FreeTierStatus.FREE_LIMITED) FreeTierAvailability.LIMITED_FREE_QUOTA
                else FreeTierAvailability.VERIFIED_FREE
            model.freeTierEligible == false -> FreeTierAvailability.PAID_ONLY_PUBLIC
            else -> FreeTierAvailability.UNKNOWN
        }

        val paidAuthState = computePaidAuthorizationState(provider, model, nowMillis)

        // Check active entitlements matching this provider & model
        val activeEntitlements = entitlements.filter { ent ->
            ent.providerId == provider.id &&
                (ent.verificationStatus == EntitlementVerificationStatus.API_VERIFIED ||
                    ent.verificationStatus == EntitlementVerificationStatus.USER_DECLARED_NOT_VERIFIED) &&
                (ent.validUntil == null || ent.validUntil > nowMillis) &&
                entitlementCoversModel(ent, model.modelId)
        }
        val matchedSub = activeEntitlements.firstOrNull {
            it.planType == EntitlementPlanType.SUBSCRIPTION ||
                it.planType == EntitlementPlanType.PRO_DEVELOPER_PLAN ||
                it.planType == EntitlementPlanType.ORGANIZATION_PLAN
        }
        val matchedCredits = activeEntitlements.firstOrNull {
            (it.planType == EntitlementPlanType.PREPAID_CREDITS ||
                it.planType == EntitlementPlanType.PROMOTIONAL_CREDITS) &&
                ((it.creditsRemainingUsd ?: provider.accountCreditsRemainingUsd) ?: 0.0) > 0.0
        }
        val matchedFreePlan = activeEntitlements.firstOrNull {
            it.planType == EntitlementPlanType.FREE_PLAN
        }

        val effectiveCreditsUsd = matchedCredits?.creditsRemainingUsd ?: provider.accountCreditsRemainingUsd
        val hasUsableCredits = matchedCredits != null &&
            effectiveCreditsUsd != null &&
            effectiveCreditsUsd > 0.0

        // Check live quota cooldowns or exhaustion (model-scoped first; provider-wide only when modelId == "")
        val modelOnlyUsage = usageRecords.filter { it.providerId == provider.id && it.modelId == model.modelId }
        val accountWideUsage = usageRecords.filter { it.providerId == provider.id && it.modelId.isBlank() }
        val modelUsage = modelOnlyUsage + accountWideUsage
        val activeModelCooldown = modelOnlyUsage.maxOfOrNull { it.cooldownUntilMillis ?: 0L } ?: 0L
        val activeAccountCooldown = accountWideUsage.maxOfOrNull { it.cooldownUntilMillis ?: 0L } ?: 0L
        val activeCooldown = maxOf(activeModelCooldown, activeAccountCooldown)
        val trackedModelRateLimit = modelOnlyUsage.any {
            it.cooldownUntilMillis != null ||
                it.lastErrorCode?.contains("429") == true ||
                it.lastErrorCode?.contains("RATE_LIMITED") == true ||
                it.lastErrorCode?.contains("QUOTA_EXHAUSTED") == true
        }
        val trackedAccountRateLimit = accountWideUsage.any {
            it.cooldownUntilMillis != null ||
                it.lastErrorCode?.contains("429") == true ||
                it.lastErrorCode?.contains("RATE_LIMITED") == true ||
                it.lastErrorCode?.contains("QUOTA_EXHAUSTED") == true
        }
        val trackedRateLimit = trackedModelRateLimit || trackedAccountRateLimit
        val accountResetTracked = trackedAccountRateLimit || provider.quotaResetAt != null
        val effectiveAccountReset = maxOf(activeAccountCooldown, provider.quotaResetAt ?: 0L)
        val effectiveAnyReset = maxOf(activeCooldown, provider.quotaResetAt ?: 0L)

        val isRateLimited = activeCooldown > nowMillis ||
            (!trackedModelRateLimit &&
                model.lastTestStatus == ProviderHealthStatus.RATE_LIMITED &&
                (!accountResetTracked || effectiveAccountReset > nowMillis)) ||
            (provider.healthStatus == ProviderHealthStatus.RATE_LIMITED &&
                (effectiveAccountReset > nowMillis ||
                    (!accountResetTracked && !trackedModelRateLimit && model.lastSuccessfulInferenceAt == null)))

        // Monthly request/token limit enforcement across current UTC month
        val monthKey = QuotaManager.currentMonthlyKey(nowMillis)
        val monthlyProviderUsage = usageRecords.filter {
            it.providerId == provider.id && QuotaManager.isRecordInMonthlyPeriod(it.periodKey, monthKey)
        }
        val monthlyRequestCount = monthlyProviderUsage.sumOf { it.requestCount }
        val monthlyTokenCount = monthlyProviderUsage.sumOf { it.totalTokens }
        val isMonthlyLimitExhausted =
            (provider.monthlyRequestLimit != null && monthlyRequestCount >= provider.monthlyRequestLimit) ||
                (provider.monthlyTokenLimit != null && monthlyTokenCount >= provider.monthlyTokenLimit)

        // Provider-wide exhaustion must come from account-wide usage/reset/monthly limits, never from an expired timestamp or a sibling model's per-model TPM limit.
        val isQuotaExhausted = isMonthlyLimitExhausted ||
            (provider.healthStatus == ProviderHealthStatus.QUOTA_EXHAUSTED &&
                (!accountResetTracked || effectiveAccountReset > nowMillis)) ||
            (model.lastTestStatus == ProviderHealthStatus.QUOTA_EXHAUSTED &&
                (!(trackedRateLimit || provider.quotaResetAt != null) || effectiveAnyReset > nowMillis))

        val quotaRemainingSummary = buildQuotaSummaryText(provider, modelUsage, monthlyRequestCount, monthlyTokenCount)
        val hasLiveQuota = modelUsage.any {
            it.providerRemainingRequests != null ||
                it.providerRemainingTokens != null ||
                it.providerLimitRequests != null ||
                it.providerLimitTokens != null
        }
        val quotaExposed = hasLiveQuota || provider.providerReportedQuota.isNotBlank()
        val inferenceVerified = model.lastSuccessfulInferenceAt != null
        val ownerAcceptedBy = ModelRegistrationProfileCodec.ownerAcceptedBy(model.capabilityTestSummary)
        val estimatedCost = estimateCostUsd(publicPricing, 1000)

        fun buildEval(
            status: ModelAvailabilityStatus,
            legacyCost: CostClassification,
            eligible: Boolean,
            requiresPaid: Boolean,
            billable: Boolean,
            freeAvail: FreeTierAvailability,
            matchedEnt: AiEntitlementEntity?,
            subCovered: Boolean,
            credCovered: Boolean,
            estCost: Double?,
            explanation: String,
            intelligenceState: ModelIntelligenceState,
            retryEligible: Boolean
        ) = ModelPolicyEvaluation(
            status = status,
            legacyCostClassification = legacyCost,
            eligibleForAutoRouting = eligible,
            requiresExplicitPaidApproval = requiresPaid,
            isBillable = billable,
            publicPricing = publicPricing,
            freeTierAvailability = freeAvail,
            matchedEntitlement = matchedEnt,
            subscriptionCovered = subCovered,
            creditCovered = credCovered,
            creditBalanceUsd = effectiveCreditsUsd,
            estimatedRequestCostUsd = estCost,
            paidUsageAuthorization = paidAuthState,
            remainingQuotaSummary = quotaRemainingSummary,
            explanation = explanation,
            intelligenceState = intelligenceState,
            inferenceVerified = inferenceVerified,
            retryEligible = retryEligible,
            quotaExposed = quotaExposed,
            lastCheckedAt = model.lastCheckedAt ?: model.lastVerifiedAt,
            lastSuccessfulInferenceAt = model.lastSuccessfulInferenceAt,
            lastErrorCategory = model.lastErrorCategory,
            successCount = model.successCount,
            failureCount = model.failureCount,
            avgLatencyMs = model.avgLatencyMs,
            ownerAcceptedBy = ownerAcceptedBy
        )

        // 0. Non-chat model guard (Whisper/TTS/Embeddings/Moderation cannot serve chat completions)
        if (!model.isChatCapable || model.accountAccessStatus.equals("NON_CHAT", ignoreCase = true)) {
            return buildEval(
                status = ModelAvailabilityStatus.UNSUPPORTED_CAPABILITY,
                legacyCost = mapLegacyCost(freeTierAvail, publicPricing),
                eligible = false,
                requiresPaid = false,
                billable = false,
                freeAvail = freeTierAvail,
                matchedEnt = null,
                subCovered = false,
                credCovered = false,
                estCost = null,
                explanation = "Non-chat model '${model.modelId}' (audio/TTS/embeddings/guard) is excluded from chat routing.",
                intelligenceState = ModelIntelligenceState.UNSUPPORTED_CAPABILITY,
                retryEligible = false
            )
        }

        // 1. Key invalid or missing
        if (!hasValidKey || provider.healthStatus == ProviderHealthStatus.INVALID_KEY) {
            return buildEval(
                status = ModelAvailabilityStatus.INVALID_KEY,
                legacyCost = mapLegacyCost(freeTierAvail, publicPricing),
                eligible = false,
                requiresPaid = false,
                billable = freeTierAvail == FreeTierAvailability.PAID_ONLY_PUBLIC,
                freeAvail = freeTierAvail,
                matchedEnt = matchedSub ?: matchedCredits ?: matchedFreePlan,
                subCovered = matchedSub != null,
                credCovered = hasUsableCredits,
                estCost = estimatedCost,
                explanation = "No valid encrypted API key is active for ${provider.displayName}.",
                intelligenceState = ModelIntelligenceState.INVALID_CREDENTIALS,
                retryEligible = false
            )
        }

        // 1b. Rate-limited or quota exhausted always blocks retries until cooldown resets (including owner-accepted models)
        if (isRateLimited || isQuotaExhausted) {
            return buildEval(
                status = ModelAvailabilityStatus.RATE_LIMITED,
                legacyCost = mapLegacyCost(freeTierAvail, publicPricing),
                eligible = false,
                requiresPaid = false,
                billable = freeTierAvail == FreeTierAvailability.PAID_ONLY_PUBLIC,
                freeAvail = freeTierAvail,
                matchedEnt = matchedSub ?: matchedCredits ?: matchedFreePlan,
                subCovered = matchedSub != null,
                credCovered = hasUsableCredits,
                estCost = estimatedCost,
                explanation = "Rate limit or quota temporarily exhausted for ${provider.displayName}/${model.modelId}.",
                intelligenceState = ModelIntelligenceState.RATE_LIMITED,
                retryEligible = true
            )
        }

        val isOpenRouterPaid = FreeCostPolicyValidator.isOpenRouterProvider(provider.id, provider.baseUrl) &&
            !model.modelId.trim().lowercase().endsWith(":free")
        val hasPositivePaidPrice = (publicPricing.inputPricePerMillionUsd ?: 0.0) > 0.0 ||
            (publicPricing.outputPricePerMillionUsd ?: 0.0) > 0.0
        val isBillableCandidate = freeTierAvail == FreeTierAvailability.PAID_ONLY_PUBLIC ||
            provider.freeTierStatus == FreeTierStatus.PAID_ONLY ||
            isOpenRouterPaid ||
            (hasPositivePaidPrice &&
                freeTierAvail != FreeTierAvailability.VERIFIED_FREE &&
                freeTierAvail != FreeTierAvailability.LIMITED_FREE_QUOTA)
        val allowOwnerNonBillableOverride = ownerAcceptedBy != null &&
            model.isEnabled &&
            !isBillableCandidate &&
            (provider.freeTierStatus == FreeTierStatus.FREE_VERIFIED ||
                provider.freeTierStatus == FreeTierStatus.FREE_LIMITED)

        // 1c. Owner acceptance for a non-billable chat model on a free-tier provider clears prior access rejections,
        // without ever bypassing key checks, rate-limit/quota cooldowns, or billing/cap authorization.
        if (allowOwnerNonBillableOverride) {
            return buildEval(
                status = when {
                    matchedSub != null -> ModelAvailabilityStatus.READY_SUBSCRIPTION
                    hasUsableCredits -> ModelAvailabilityStatus.READY_CREDITS
                    else -> ModelAvailabilityStatus.READY_FREE_QUOTA
                },
                legacyCost = mapLegacyCost(freeTierAvail, publicPricing),
                eligible = true,
                requiresPaid = false,
                billable = false,
                freeAvail = freeTierAvail,
                matchedEnt = matchedSub ?: matchedCredits ?: matchedFreePlan,
                subCovered = matchedSub != null,
                credCovered = hasUsableCredits,
                estCost = 0.0,
                explanation = "Accepted by $ownerAcceptedBy (zero-cost non-billable override).",
                intelligenceState = ModelIntelligenceState.ACTIVE,
                retryEligible = true
            )
        }

        // 2. Model explicitly reported unavailable, retired, or blocked
        // (If owner accepted a billable/entitled model, skip stale rejection here and continue through billing/cap checks.)
        if ((ownerAcceptedBy == null || !model.isEnabled) && (
                model.lastTestStatus == ProviderHealthStatus.MODEL_UNAVAILABLE ||
                    model.accountAccessStatus.equals("UNAVAILABLE", ignoreCase = true) ||
                    !model.retryEligible
                )
        ) {
            val blockedReason = model.statusReason.ifBlank {
                "Provider reported model '${model.modelId}' is unavailable or retired for this account."
            }
            return buildEval(
                status = ModelAvailabilityStatus.UNAVAILABLE,
                legacyCost = mapLegacyCost(freeTierAvail, publicPricing),
                eligible = false,
                requiresPaid = false,
                billable = freeTierAvail == FreeTierAvailability.PAID_ONLY_PUBLIC,
                freeAvail = freeTierAvail,
                matchedEnt = matchedSub ?: matchedCredits ?: matchedFreePlan,
                subCovered = matchedSub != null,
                credCovered = hasUsableCredits,
                estCost = estimatedCost,
                explanation = blockedReason,
                intelligenceState = ModelIntelligenceState.BLOCKED,
                retryEligible = false
            )
        }

        // 2b. Temporary outage cooldown (HTTP 5xx / timeout) — distinct from permanent BLOCKED
        if (model.lastTestStatus == ProviderHealthStatus.NETWORK_ERROR && activeCooldown > nowMillis) {
            return buildEval(
                status = ModelAvailabilityStatus.UNAVAILABLE,
                legacyCost = mapLegacyCost(freeTierAvail, publicPricing),
                eligible = false,
                requiresPaid = false,
                billable = freeTierAvail == FreeTierAvailability.PAID_ONLY_PUBLIC,
                freeAvail = freeTierAvail,
                matchedEnt = matchedSub ?: matchedCredits ?: matchedFreePlan,
                subCovered = matchedSub != null,
                credCovered = hasUsableCredits,
                estCost = estimatedCost,
                explanation = model.statusReason.ifBlank {
                    "Temporary network or server outage cooldown active for ${model.modelId}."
                },
                intelligenceState = ModelIntelligenceState.TEMPORARILY_UNAVAILABLE,
                retryEligible = true
            )
        }

        // 3. Rate-limited or quota exhausted
        if (isRateLimited || isQuotaExhausted) {
            return buildEval(
                status = ModelAvailabilityStatus.RATE_LIMITED,
                legacyCost = mapLegacyCost(freeTierAvail, publicPricing),
                eligible = false,
                requiresPaid = false,
                billable = freeTierAvail == FreeTierAvailability.PAID_ONLY_PUBLIC,
                freeAvail = freeTierAvail,
                matchedEnt = matchedSub ?: matchedCredits ?: matchedFreePlan,
                subCovered = matchedSub != null,
                credCovered = hasUsableCredits,
                estCost = estimatedCost,
                explanation = "Rate limit or quota temporarily exhausted for ${provider.displayName}/${model.modelId}.",
                intelligenceState = ModelIntelligenceState.RATE_LIMITED,
                retryEligible = true
            )
        }

        val readyIntelligenceState = when {
            model.lastTestStatus == ProviderHealthStatus.NETWORK_ERROR -> ModelIntelligenceState.TEMPORARILY_UNAVAILABLE
            inferenceVerified -> ModelIntelligenceState.ACTIVE
            else -> ModelIntelligenceState.CHECKING
        }

        // 4. Eligible under Free Quota (even if public pricing is paid for pay-as-you-go!)
        val freePolicyEval = FreeCostPolicyValidator.evaluate(provider, model)
        val hasFreePlanEntitlement = matchedFreePlan != null &&
            (provider.isBuiltIn || provider.allowUnknownCostApproval || model.freeTierEligible == true)
        if (freePolicyEval.eligibleForAutoRouting ||
            (freeTierAvail == FreeTierAvailability.VERIFIED_FREE && provider.freeTierStatus != FreeTierStatus.PAID_ONLY) ||
            (freeTierAvail == FreeTierAvailability.LIMITED_FREE_QUOTA && provider.freeTierStatus != FreeTierStatus.PAID_ONLY) ||
            hasFreePlanEntitlement
        ) {
            val entSource = matchedFreePlan?.verificationStatus?.name ?: "PROVIDER_FREE_TIER"
            val readyMsg = if (inferenceVerified) {
                "Verified via live inference & usable within free quota ($entSource)."
            } else {
                "Eligible under free quota ($entSource); awaiting first live inference probe."
            }
            return buildEval(
                status = ModelAvailabilityStatus.READY_FREE_QUOTA,
                legacyCost = if (provider.freeTierStatus == FreeTierStatus.FREE_LIMITED) CostClassification.FREE_LIMITED else CostClassification.FREE_VERIFIED,
                eligible = true,
                requiresPaid = false,
                billable = false,
                freeAvail = if (freeTierAvail == FreeTierAvailability.UNKNOWN) FreeTierAvailability.LIMITED_FREE_QUOTA else freeTierAvail,
                matchedEnt = matchedFreePlan,
                subCovered = false,
                credCovered = hasUsableCredits,
                estCost = 0.0,
                explanation = readyMsg,
                intelligenceState = readyIntelligenceState,
                retryEligible = true
            )
        }

        // 5. Eligible under Active Subscription
        if (matchedSub != null) {
            return buildEval(
                status = ModelAvailabilityStatus.READY_SUBSCRIPTION,
                legacyCost = mapLegacyCost(freeTierAvail, publicPricing),
                eligible = true,
                requiresPaid = false,
                billable = false,
                freeAvail = freeTierAvail,
                matchedEnt = matchedSub,
                subCovered = true,
                credCovered = hasUsableCredits,
                estCost = 0.0,
                explanation = "Covered by ${matchedSub.planName} (${matchedSub.verificationStatus.name}).",
                intelligenceState = readyIntelligenceState,
                retryEligible = true
            )
        }

        // 6. Eligible under Prepaid/Promotional Credits
        if (hasUsableCredits) {
            val balLabel = effectiveCreditsUsd?.let { "$${"%.2f".format(it)} remaining" } ?: "active credits"
            return buildEval(
                status = ModelAvailabilityStatus.READY_CREDITS,
                legacyCost = mapLegacyCost(freeTierAvail, publicPricing),
                eligible = true,
                requiresPaid = false,
                billable = false,
                freeAvail = freeTierAvail,
                matchedEnt = matchedCredits,
                subCovered = false,
                credCovered = true,
                estCost = estimatedCost,
                explanation = "Covered by account credits ($balLabel).",
                intelligenceState = readyIntelligenceState,
                retryEligible = true
            )
        }

        // 7. Unknown pricing / unverified custom provider without explicit paid confirmation
        if (freeTierAvail == FreeTierAvailability.UNKNOWN && !publicPricing.isPricingKnown && !provider.allowUnknownCostApproval) {
            return buildEval(
                status = ModelAvailabilityStatus.UNKNOWN_CHECKING,
                legacyCost = CostClassification.UNKNOWN_COST,
                eligible = false,
                requiresPaid = true,
                billable = false,
                freeAvail = FreeTierAvailability.UNKNOWN,
                matchedEnt = null,
                subCovered = false,
                credCovered = false,
                estCost = null,
                explanation = "Pricing, quota, and account entitlement are not yet verified. Run model discovery, register an entitlement, or approve paid usage.",
                intelligenceState = ModelIntelligenceState.UNKNOWN_COST,
                retryEligible = true
            )
        }

        // 8. Paid model or explicitly approved custom provider
        if (paidAuthState == PaidUsageAuthorizationState.ENABLED_WITH_CAP) {
            return buildEval(
                status = ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED,
                legacyCost = CostClassification.PAID_ONLY,
                eligible = true,
                requiresPaid = false,
                billable = true,
                freeAvail = freeTierAvail,
                matchedEnt = null,
                subCovered = false,
                credCovered = false,
                estCost = estimatedCost,
                explanation = "Paid usage explicitly authorized within spending cap.",
                intelligenceState = if (inferenceVerified) ModelIntelligenceState.ACTIVE else ModelIntelligenceState.PAID_APPROVAL_REQUIRED,
                retryEligible = true
            )
        }

        val reason = when (paidAuthState) {
            PaidUsageAuthorizationState.CAP_REACHED ->
                "Authorized paid spending limit reached. Paid usage stopped."
            PaidUsageAuthorizationState.PROVIDER_NO_HARD_CAP_BLOCKED ->
                "Provider cannot enforce a hard spending cap; paid usage remains disabled by default."
            else ->
                "Model is billable (${publicPricing.formatSummary()}) and paid usage is disabled by default."
        }

        return buildEval(
            status = ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED,
            legacyCost = if (freeTierAvail == FreeTierAvailability.PAID_ONLY_PUBLIC || publicPricing.isPricingKnown) {
                CostClassification.PAID_ONLY
            } else {
                CostClassification.UNKNOWN_COST
            },
            eligible = false,
            requiresPaid = true,
            billable = true,
            freeAvail = freeTierAvail,
            matchedEnt = null,
            subCovered = false,
            credCovered = false,
            estCost = estimatedCost,
            explanation = reason,
            intelligenceState = ModelIntelligenceState.PAID_APPROVAL_REQUIRED,
            retryEligible = false
        )
    }

    fun effectiveProviderPaidSpent(
        provider: AiProviderEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): Double {
        val lastAt = provider.lastSuccessAt ?: return provider.paidSpentUsd
        return if (QuotaManager.currentSpendPeriodKey(provider.paidPeriod, lastAt) !=
            QuotaManager.currentSpendPeriodKey(provider.paidPeriod, nowMillis)
        ) {
            0.0
        } else {
            provider.paidSpentUsd
        }
    }

    fun effectiveModelPaidSpent(
        provider: AiProviderEntity,
        model: AiModelEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): Double {
        val lastAt = model.lastSuccessfulInferenceAt ?: return model.paidSpentUsd
        return if (QuotaManager.currentSpendPeriodKey(provider.paidPeriod, lastAt) !=
            QuotaManager.currentSpendPeriodKey(provider.paidPeriod, nowMillis)
        ) {
            0.0
        } else {
            model.paidSpentUsd
        }
    }

    fun computePaidAuthorizationState(
        provider: AiProviderEntity,
        model: AiModelEntity,
        nowMillis: Long = System.currentTimeMillis()
    ): PaidUsageAuthorizationState {
        val hasProviderCap = provider.paidUsageEnabled && provider.paidMaxSpendUsd > 0.0
        val hasModelCap = model.paidUsageApproved && model.paidMaxSpendUsd > 0.0
        if (!hasProviderCap && !hasModelCap) {
            return PaidUsageAuthorizationState.DISABLED
        }
        val cap = if (hasModelCap) model.paidMaxSpendUsd else provider.paidMaxSpendUsd
        val spent = if (hasModelCap) {
            effectiveModelPaidSpent(provider, model, nowMillis)
        } else {
            effectiveProviderPaidSpent(provider, nowMillis)
        }
        if (cap <= 0.0) {
            return PaidUsageAuthorizationState.DISABLED
        }
        if (spent >= cap) {
            return PaidUsageAuthorizationState.CAP_REACHED
        }
        return PaidUsageAuthorizationState.ENABLED_WITH_CAP
    }

    private fun entitlementCoversModel(ent: AiEntitlementEntity, modelId: String): Boolean {
        val csv = ent.includedModelsCsv.trim()
        if (csv.isEmpty() || csv == "*") return true
        val cleanModel = modelId.trim().removePrefix("models/").lowercase()
        val allowed = csv.split(",").map { it.trim().lowercase() }.filter { it.isNotEmpty() }
        return allowed.any { pattern ->
            pattern == "*" || cleanModel == pattern || (pattern.endsWith("*") && cleanModel.startsWith(pattern.dropLast(1)))
        }
    }

    private fun estimateCostUsd(pricing: PublicPricingInfo, tokens: Int): Double? {
        val inPrice = pricing.inputPricePerMillionUsd ?: return null
        val outPrice = pricing.outputPricePerMillionUsd ?: inPrice
        val avgPerMillion = (inPrice + outPrice) / 2.0
        return (tokens / 1_000_000.0) * avgPerMillion
    }

    private fun mapLegacyCost(avail: FreeTierAvailability, pricing: PublicPricingInfo): CostClassification = when {
        avail == FreeTierAvailability.VERIFIED_FREE -> CostClassification.FREE_VERIFIED
        avail == FreeTierAvailability.LIMITED_FREE_QUOTA -> CostClassification.FREE_LIMITED
        avail == FreeTierAvailability.PAID_ONLY_PUBLIC || pricing.isPricingKnown -> CostClassification.PAID_ONLY
        else -> CostClassification.UNKNOWN_COST
    }

    private fun buildQuotaSummaryText(
        provider: AiProviderEntity,
        usages: List<AiQuotaUsageEntity>,
        monthlyRequestCount: Int = 0,
        monthlyTokenCount: Long = 0L
    ): String {
        val latest = usages.maxByOrNull { it.updatedAt }
        val parts = mutableListOf<String>()
        if (latest?.providerRemainingRequests != null) {
            val lim = latest.providerLimitRequests?.toString() ?: "?"
            parts += "Live Req: ${latest.providerRemainingRequests}/$lim"
        }
        if (latest?.providerRemainingTokens != null) {
            val lim = latest.providerLimitTokens?.toString() ?: "?"
            parts += "Live Tok: ${latest.providerRemainingTokens}/$lim"
        }
        if (parts.isEmpty() && provider.monthlyRequestLimit != null) {
            parts += "Monthly Req: $monthlyRequestCount/${provider.monthlyRequestLimit}"
        }
        if (parts.isEmpty() && provider.monthlyTokenLimit != null) {
            parts += "Monthly Tok: $monthlyTokenCount/${provider.monthlyTokenLimit}"
        }
        if (parts.isEmpty() && provider.providerReportedQuota.isNotBlank()) {
            parts += provider.providerReportedQuota
        }
        if (parts.isEmpty()) {
            val docParts = mutableListOf<String>()
            provider.rpmLimit?.let { docParts += "${it} RPM" }
            provider.rpdLimit?.let { docParts += "${it} RPD" }
            provider.tpmLimit?.let { docParts += "${it} TPM" }
            if (docParts.isNotEmpty()) {
                parts += "Doc Limit: ${docParts.joinToString(", ")} (Live: NOT EXPOSED)"
            }
        }
        return parts.firstOrNull() ?: "Remaining quota: NOT EXPOSED"
    }
}

/**
 * Strict input & transport security validator for AI providers, URLs, protocols, DNS, and headers.
 */
object ProviderSecurityValidator {

    private val HEADER_NAME_REGEX = Regex("^[A-Za-z0-9\\-]{1,64}$")
    private val HOSTNAME_REGEX = Regex("^[A-Za-z0-9.\\-\\[\\]:]{1,253}$")
    private val SENSITIVE_HEADER_NAMES = setOf(
        "authorization",
        "proxy-authorization",
        "x-api-key",
        "x-goog-api-key",
        "api-key",
        "cookie",
        "set-cookie",
        "x-auth-token"
    )

    fun validateHttpsUrl(rawUrl: String): ProviderValidationResult {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return ProviderValidationResult(false, "err_provider_url_required")
        }
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
            return ProviderValidationResult(false, "err_provider_url_invalid")
        }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return ProviderValidationResult(false, "err_provider_url_invalid")
        }

        if (!"https".equals(uri.scheme, ignoreCase = true)) {
            return ProviderValidationResult(false, "err_provider_https_only")
        }

        if (!uri.rawUserInfo.isNullOrEmpty() || uri.rawAuthority?.contains("@") == true) {
            return ProviderValidationResult(false, "err_provider_url_invalid")
        }

        if (uri.port != -1 && uri.port != 443) {
            return ProviderValidationResult(false, "err_provider_url_invalid")
        }

        val host = uri.host?.lowercase()?.trim()
        if (host.isNullOrEmpty() || !HOSTNAME_REGEX.matches(host)) {
            return ProviderValidationResult(false, "err_provider_url_invalid")
        }

        if (isDisallowedHost(host)) {
            return ProviderValidationResult(false, "err_provider_host_blocked")
        }

        return ProviderValidationResult(true)
    }

    fun isDisallowedHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("[").removeSuffix("]").trimEnd('.')
        if (h.isEmpty()) return true
        if (h == "localhost" || h.endsWith(".localhost")) return true
        if (h == "127.0.0.1" || h == "0.0.0.0" || h == "::1" || h == "::") return true
        if (h.endsWith(".local") || h.endsWith(".internal") || h.endsWith(".lan") || h.endsWith(".home")) return true
        if (h == "metadata.google.internal" || h == "169.254.169.254") return true
        if (h.startsWith("127.")) return true
        if (h.startsWith("0.")) return true
        if (h.startsWith("10.")) return true
        if (h.startsWith("192.168.")) return true
        if (h.startsWith("169.254.")) return true
        if (h.startsWith("172.")) {
            val second = h.split(".").getOrNull(1)?.toIntOrNull()
            if (second != null && second in 16..31) return true
        }
        if (h.startsWith("100.")) {
            val second = h.split(".").getOrNull(1)?.toIntOrNull()
            if (second != null && second in 64..127) return true
        }
        if (h.all { it.isDigit() } || h.startsWith("0x")) return true
        if (h.startsWith("fc") || h.startsWith("fd") || h.startsWith("fe80")) return true
        if (h.contains("::ffff:")) return true
        return false
    }

    fun isPrivateOrBlockedAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress ||
            address.isLoopbackAddress ||
            address.isLinkLocalAddress ||
            address.isSiteLocalAddress ||
            address.isMulticastAddress
        ) {
            return true
        }
        val bytes = address.address
        if (address is Inet4Address && bytes.size == 4) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            if (b0 == 0) return true
            if (b0 == 10) return true
            if (b0 == 127) return true
            if (b0 == 169 && b1 == 254) return true
            if (b0 == 172 && b1 in 16..31) return true
            if (b0 == 192 && b1 == 168) return true
            if (b0 == 100 && b1 in 64..127) return true
            if (b0 >= 224) return true
        }
        if (address is Inet6Address && bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            if ((b0 and 0xFE) == 0xFC) return true
            val isV4Mapped = (0..9).all { bytes[it].toInt() == 0 } &&
                (bytes[10].toInt() and 0xFF) == 0xFF &&
                (bytes[11].toInt() and 0xFF) == 0xFF
            if (isV4Mapped) {
                val ipv4 = InetAddress.getByAddress(bytes.copyOfRange(12, 16))
                return isPrivateOrBlockedAddress(ipv4)
            }
        }
        return false
    }

    fun validateResolvedHost(
        host: String,
        dnsResolver: DnsResolver = SystemDnsResolver
    ): ProviderValidationResult {
        if (isDisallowedHost(host)) {
            return ProviderValidationResult(false, "err_provider_host_blocked")
        }
        val addresses = try {
            dnsResolver.resolveAll(host)
        } catch (_: Exception) {
            return ProviderValidationResult(false, "err_provider_dns_failed")
        }
        if (addresses.isEmpty()) {
            return ProviderValidationResult(false, "err_provider_dns_failed")
        }
        if (addresses.any { isPrivateOrBlockedAddress(it) }) {
            return ProviderValidationResult(false, "err_provider_host_blocked")
        }
        return ProviderValidationResult(true)
    }

    fun validateAuthHeaderName(headerName: String): ProviderValidationResult {
        val clean = headerName.trim()
        if (!HEADER_NAME_REGEX.matches(clean)) {
            return ProviderValidationResult(false, "err_provider_header_invalid", clean)
        }
        return ProviderValidationResult(true)
    }

    fun validateCustomHeaders(headers: Map<String, String>): ProviderValidationResult {
        for ((name, value) in headers) {
            val cleanName = name.trim()
            if (!HEADER_NAME_REGEX.matches(cleanName)) {
                return ProviderValidationResult(false, "err_provider_header_invalid", cleanName)
            }
            if (value.contains('\r') || value.contains('\n') || value.length > 512) {
                return ProviderValidationResult(false, "err_provider_header_invalid", cleanName)
            }
        }
        return ProviderValidationResult(true)
    }

    fun stripSecretHeaders(headers: Map<String, String>): Map<String, String> =
        headers.filterKeys { key ->
            val lower = key.trim().lowercase()
            lower !in SENSITIVE_HEADER_NAMES && !lower.contains("token") && !lower.contains("secret") && !lower.contains("key")
        }

    fun isProtocolSupportedForExecution(format: ApiFormat): Boolean =
        format == ApiFormat.OPENAI_COMPATIBLE ||
            format == ApiFormat.GEMINI_COMPATIBLE ||
            format == ApiFormat.ANTHROPIC_COMPATIBLE

    fun supportedCustomFormats(): List<ApiFormat> =
        listOf(ApiFormat.OPENAI_COMPATIBLE, ApiFormat.GEMINI_COMPATIBLE, ApiFormat.ANTHROPIC_COMPATIBLE)

    fun validateCustomProviderInput(
        displayName: String,
        baseUrl: String,
        format: ApiFormat,
        modelId: String,
        customHeaders: Map<String, String> = emptyMap(),
        modelsEndpoint: String = "",
        authType: AuthType = AuthType.BEARER_TOKEN,
        customAuthHeaderName: String = ""
    ): ProviderValidationResult {
        if (displayName.trim().length < 2 || displayName.trim().length > 80) {
            return ProviderValidationResult(false, "err_provider_name_invalid")
        }
        if (!isProtocolSupportedForExecution(format)) {
            return ProviderValidationResult(false, "err_provider_protocol_unsupported")
        }
        val urlCheck = validateHttpsUrl(baseUrl)
        if (!urlCheck.isValid) return urlCheck

        if (modelsEndpoint.isNotBlank()) {
            if (modelsEndpoint.contains("://")) {
                val epCheck = validateHttpsUrl(modelsEndpoint)
                if (!epCheck.isValid) return epCheck
            } else if (!modelsEndpoint.trim().startsWith("/") || modelsEndpoint.contains("..")) {
                return ProviderValidationResult(false, "err_provider_url_invalid")
            }
        }

        if (authType == AuthType.CUSTOM_HEADER) {
            val authHeaderCheck = validateAuthHeaderName(customAuthHeaderName)
            if (!authHeaderCheck.isValid) return authHeaderCheck
        }

        val headerCheck = validateCustomHeaders(customHeaders)
        if (!headerCheck.isValid) return headerCheck

        if (modelId.trim().isEmpty() || modelId.trim().length > 160) {
            return ProviderValidationResult(false, "err_model_id_required")
        }

        return ProviderValidationResult(true)
    }

    fun parseHeadersText(raw: String): Result<Map<String, String>> = runCatching {
        val result = linkedMapOf<String, String>()
        raw.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { line ->
                val idx = line.indexOf(':')
                if (idx <= 0) throw IllegalArgumentException("Invalid header line")
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                val check = validateCustomHeaders(mapOf(key to value))
                if (!check.isValid) throw IllegalArgumentException("Invalid header")
                result[key] = value
            }
        result
    }
}
