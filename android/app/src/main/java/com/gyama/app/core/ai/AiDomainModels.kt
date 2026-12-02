package com.gyama.app.core.ai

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
    val quotaHeader: String? = null
)

data class ProviderValidationResult(
    val isValid: Boolean,
    val errorKey: String? = null,
    val errorDetail: String? = null
)

/**
 * Strict input & transport security validator for AI providers, URLs, protocols, and headers.
 * Enforces HTTPS-only endpoints, blocks private/loopback/link-local addresses, blocks CRLF header
 * injection, and rejects arbitrary executable configuration.
 */
object ProviderSecurityValidator {

    private val HEADER_NAME_REGEX = Regex("^[A-Za-z0-9\\-]{1,64}$")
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
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            return ProviderValidationResult(false, "err_provider_url_invalid")
        }

        if (!"https".equals(uri.scheme, ignoreCase = true)) {
            return ProviderValidationResult(false, "err_provider_https_only")
        }

        val host = uri.host?.lowercase()?.trim()
        if (host.isNullOrEmpty()) {
            return ProviderValidationResult(false, "err_provider_url_invalid")
        }

        if (isDisallowedHost(host)) {
            return ProviderValidationResult(false, "err_provider_host_blocked")
        }

        return ProviderValidationResult(true)
    }

    fun isDisallowedHost(host: String): Boolean {
        val h = host.lowercase().removePrefix("[").removeSuffix("]")
        if (h == "localhost" || h == "127.0.0.1" || h == "0.0.0.0" || h == "::1") return true
        if (h.endsWith(".local") || h.endsWith(".internal")) return true
        if (h.startsWith("10.")) return true
        if (h.startsWith("192.168.")) return true
        if (h.startsWith("169.254.")) return true
        if (h.startsWith("172.")) {
            val parts = h.split(".")
            val second = parts.getOrNull(1)?.toIntOrNull()
            if (second != null && second in 16..31) return true
        }
        return false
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

    fun validateCustomProviderInput(
        displayName: String,
        baseUrl: String,
        format: ApiFormat,
        modelId: String,
        customHeaders: Map<String, String> = emptyMap(),
        modelsEndpoint: String = ""
    ): ProviderValidationResult {
        if (displayName.trim().length < 2 || displayName.trim().length > 80) {
            return ProviderValidationResult(false, "err_provider_name_invalid")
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
                if (idx <= 0) throw IllegalArgumentException("Invalid header line: $line")
                val key = line.substring(0, idx).trim()
                val value = line.substring(idx + 1).trim()
                val check = validateCustomHeaders(mapOf(key to value))
                if (!check.isValid) throw IllegalArgumentException("Invalid header: $key")
                result[key] = value
            }
        result
    }
}
