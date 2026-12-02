package com.gyama.app.core.ai

import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

enum class ApiFormat {
    OPENAI_COMPATIBLE,
    GEMINI_COMPATIBLE,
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
    val maxTokens: Int = 1024
)

data class AiResponse(
    val text: String,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val totalTokens: Int? = null,
    val providerQuotaHeader: String? = null
)

data class DiscoveredModel(
    val modelId: String,
    val displayName: String,
    val contextWindow: Int? = null,
    val supportsJsonMode: Boolean = false,
    val supportsVision: Boolean = false,
    val supportsTools: Boolean = false,
    val supportsStreaming: Boolean = false,
    val isFreeVerified: Boolean = false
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
    val inferenceSucceeded: Boolean = false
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

interface DnsResolver {
    fun resolveAll(host: String): List<InetAddress>
}

object SystemDnsResolver : DnsResolver {
    override fun resolveAll(host: String): List<InetAddress> =
        InetAddress.getAllByName(host).toList()
}

/**
 * Strict Zero-Cost Policy Validator.
 *
 * Guarantees:
 * - Only explicitly verified free models (`isFreeVerified == true`) on verified free-tier providers
 *   can be eligible for automatic routing.
 * - `isFreeVerified == false` models are NEVER eligible for automatic routing.
 * - Paid and unknown-cost models are blocked by default.
 * - OpenRouter models MUST explicitly end with `:free` regardless of provider status.
 * - Manual model IDs undergo the exact same verification rules as catalog models.
 */
object FreeCostPolicyValidator {

    private val VERIFIED_FREE_EXACT_BY_PROVIDER: Map<String, Set<String>> = mapOf(
        "google_gemini" to setOf(
            "gemini-2.5-flash",
            "gemini-2.5-flash-lite",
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
            "qwen-qwq-32b"
        ),
        "cerebras" to setOf(
            "llama-3.3-70b",
            "llama3.1-8b",
            "qwen-3-32b"
        ),
        "mistral_free" to setOf(
            "mistral-small-latest",
            "open-mistral-nemo"
        ),
        "github_models" to setOf(
            "gpt-4o-mini",
            "llama-3.3-70b-instruct",
            "phi-4"
        )
    )

    private val VERIFIED_FREE_PREFIXES_BY_PROVIDER: Map<String, List<String>> = mapOf(
        "google_gemini" to listOf("gemma-3-"),
        "groq" to listOf("deepseek-r1-distill-", "meta-llama/llama-4-scout")
    )

    fun isOpenRouterProvider(providerId: String, baseUrl: String): Boolean =
        providerId.equals("openrouter_free", ignoreCase = true) ||
            baseUrl.lowercase().contains("openrouter.ai")

    /**
     * Validates whether a given model ID for a provider is verified as strictly zero-cost.
     * Custom providers always return false because their billing cannot be verified offline.
     */
    fun isKnownVerifiedFreeModel(
        providerId: String,
        baseUrl: String,
        modelId: String,
        isBuiltIn: Boolean = true
    ): Boolean {
        val cleanId = modelId.trim().removePrefix("models/").lowercase()
        if (cleanId.isEmpty()) return false

        // OpenRouter requires explicit ":free" model suffix unconditionally
        if (isOpenRouterProvider(providerId, baseUrl)) {
            return cleanId.endsWith(":free")
        }

        // Custom providers cannot be verified as zero-cost automatically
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

        // Re-verify against catalog/policy rules so manually tampered or custom models cannot bypass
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
 * Strict input & transport security validator for AI providers, URLs, protocols, DNS, and headers.
 * Enforces HTTPS-only endpoints, rejects credentials in URLs, validates ports, blocks private/loopback/
 * link-local/CGNAT/ULA addresses both lexically and after DNS resolution (SSRF & DNS rebinding defense),
 * blocks CRLF header injection, and restricts execution to implemented protocols only.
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

        // Reject embedded credentials (e.g., https://trusted.com@127.0.0.1)
        if (!uri.rawUserInfo.isNullOrEmpty() || uri.rawAuthority?.contains("@") == true) {
            return ProviderValidationResult(false, "err_provider_url_invalid")
        }

        // Only standard HTTPS port (443 or omitted -1)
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
        // Reject integer/hex/octal obfuscated IPv4 literals (e.g., 2130706433, 0x7f000001)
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
            if (b0 == 0) return true // 0.0.0.0/8
            if (b0 == 10) return true // 10.0.0.0/8
            if (b0 == 127) return true // 127.0.0.0/8
            if (b0 == 169 && b1 == 254) return true // link-local / cloud metadata
            if (b0 == 172 && b1 in 16..31) return true // 172.16.0.0/12
            if (b0 == 192 && b1 == 168) return true // 192.168.0.0/16
            if (b0 == 100 && b1 in 64..127) return true // CGNAT 100.64.0.0/10
            if (b0 >= 224) return true // multicast & reserved
        }
        if (address is Inet6Address && bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            // Unique local addresses fc00::/7
            if ((b0 and 0xFE) == 0xFC) return true
            // IPv4-mapped IPv6 ::ffff:0:0/96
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

    /**
     * Resolves host via DNS and rejects any host that resolves to loopback, private,
     * link-local, metadata, CGNAT, or IPv6 unique-local addresses (SSRF / DNS rebinding defense).
     */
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
        format == ApiFormat.OPENAI_COMPATIBLE || format == ApiFormat.GEMINI_COMPATIBLE

    fun supportedCustomFormats(): List<ApiFormat> =
        listOf(ApiFormat.OPENAI_COMPATIBLE, ApiFormat.GEMINI_COMPATIBLE)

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
