package com.gyama.app.core.ai

import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStreamWriter
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import javax.net.ssl.HttpsURLConnection

data class AiHttpResponse(
    val statusCode: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap()
)

interface AiHttpClient {
    suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse>
    suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse>
}

/**
 * Pure JDK HTTPS client with strict HTTPS enforcement, DNS-rebinding/SSRF protection,
 * redirect rejection, conservative timeouts, bounded response body size, and zero secret logging.
 */
class HttpUrlConnectionAiHttpClient(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 30_000,
    private val maxResponseBytes: Int = MAX_RESPONSE_BYTES,
    private val dnsResolver: DnsResolver = SystemDnsResolver
) : AiHttpClient {

    override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
        execute(method = "GET", url = url, headers = headers, body = null)

    override suspend fun postJson(
        url: String,
        headers: Map<String, String>,
        jsonBody: String
    ): Result<AiHttpResponse> =
        execute(method = "POST", url = url, headers = headers, body = jsonBody)

    private suspend fun execute(
        method: String,
        url: String,
        headers: Map<String, String>,
        body: String?
    ): Result<AiHttpResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val urlCheck = ProviderSecurityValidator.validateHttpsUrl(url)
            if (!urlCheck.isValid) {
                throw SecurityException(urlCheck.errorKey ?: "err_provider_https_only")
            }

            val host = URI(url).host.orEmpty()
            val dnsCheck = ProviderSecurityValidator.validateResolvedHost(host, dnsResolver)
            if (!dnsCheck.isValid) {
                throw SecurityException(dnsCheck.errorKey ?: "err_provider_host_blocked")
            }

            val conn = (URL(url).openConnection() as? HttpsURLConnection)
                ?: throw SecurityException("err_provider_https_only")

            try {
                conn.requestMethod = method
                conn.connectTimeout = connectTimeoutMs
                conn.readTimeout = readTimeoutMs
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("Accept", "application/json")
                conn.setRequestProperty("User-Agent", "GYAMA-Android/2.1")
                headers.forEach { (k, v) -> conn.setRequestProperty(k, v) }

                if (body != null) {
                    conn.doOutput = true
                    conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    OutputStreamWriter(conn.outputStream, StandardCharsets.UTF_8).use { writer ->
                        writer.write(body)
                        writer.flush()
                    }
                }

                val code = conn.responseCode
                if (code in 300..399 && code != 304) {
                    throw SecurityException("err_provider_redirect_blocked")
                }

                val stream = when {
                    code == 304 -> null
                    code in 200..299 -> conn.inputStream
                    else -> conn.errorStream
                }
                val responseText = stream?.use { readBoundedUtf8(it, maxResponseBytes) }.orEmpty()

                val normalizedHeaders = linkedMapOf<String, String>()
                conn.headerFields?.forEach { (key, values) ->
                    if (!key.isNullOrBlank() && !values.isNullOrEmpty()) {
                        normalizedHeaders[key.lowercase()] = values.joinToString(", ")
                    }
                }

                AiHttpResponse(
                    statusCode = code,
                    body = responseText,
                    headers = normalizedHeaders
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 2_097_152 // 2 MiB ceiling for large /models catalogs

        internal fun readBoundedUtf8(stream: InputStream, maxBytes: Int): String {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read == -1) break
                total += read
                if (total > maxBytes) {
                    throw IllegalStateException("Provider response exceeded maximum allowed size (${maxBytes / 1024} KB).")
                }
                out.write(buffer, 0, read)
            }
            return out.toString(StandardCharsets.UTF_8.name())
        }
    }
}

data class ModelCapabilityTestResult(
    val healthResult: HealthCheckResult,
    val jsonModeSupported: Boolean? = null,
    val basicTextSucceeded: Boolean = false,
    val registrationProfile: ModelRegistrationProfile? = null,
    val latencyMs: Long? = null
)

interface AiProviderAdapter {
    fun supports(format: ApiFormat): Boolean

    /**
     * Non-billable configuration & credential/model-discovery connection test.
     * NEVER issues billable inference on unknown-cost providers or unverified models.
     */
    suspend fun testConnection(
        provider: AiProviderEntity,
        apiKey: String
    ): HealthCheckResult

    /**
     * Explicit verified-free inference test. Must ONLY be called when FreeCostPolicyValidator
     * approves the target model as strictly zero-cost.
     */
    suspend fun testFreeInference(
        provider: AiProviderEntity,
        apiKey: String,
        model: AiModelEntity
    ): HealthCheckResult

    /**
     * Safe model execution & capability probe.
     * Refuses billable or unknown-cost execution unless [allowBillableExecution] is explicitly true.
     */
    suspend fun testModelExecution(
        provider: AiProviderEntity,
        apiKey: String,
        model: AiModelEntity,
        policyEvaluation: ModelPolicyEvaluation,
        allowBillableExecution: Boolean = false,
        testJsonCapability: Boolean = false
    ): ModelCapabilityTestResult {
        if (policyEvaluation.isBillable && !allowBillableExecution && !policyEvaluation.eligibleForAutoRouting) {
            return ModelCapabilityTestResult(
                healthResult = HealthCheckResult(
                    status = ProviderHealthStatus.UNKNOWN_STATUS,
                    message = "Model '${model.modelId}' may incur charges. Explicit confirmation required before running a generation test.",
                    stage = ConnectionCheckStage.FAILED,
                    configValid = true
                ),
                basicTextSucceeded = false
            )
        }
        val useInlineSys = ModelRegistrationProfileCodec.requiresInlineSystemPrompt(model.capabilityTestSummary)
        val res = sendChat(
            provider = provider,
            apiKey = apiKey,
            modelId = model.modelId,
            request = AiRequest(
                prompt = AdapterCommon.REGISTRATION_PROBE_PROMPT,
                maxTokens = 64,
                allowBillableExecution = allowBillableExecution,
                inlineSystemPrompt = useInlineSys
            )
        )
        return res.fold(
            onSuccess = { resp ->
                val profile = AdapterCommon.parseRegistrationProfile(
                    rawText = resp.text,
                    modelId = model.modelId,
                    systemInstructionSupported = resp.systemInstructionSupported
                )
                var jsonSupported: Boolean? = if (AdapterCommon.looksLikeJsonObject(resp.text)) true else null
                if (testJsonCapability) {
                    val jsonRes = sendChat(
                        provider = provider,
                        apiKey = apiKey,
                        modelId = model.modelId,
                        request = AiRequest(
                            prompt = "Return {\"ok\":true} as valid JSON.",
                            maxTokens = 24,
                            requireJsonMode = true,
                            allowBillableExecution = allowBillableExecution,
                            inlineSystemPrompt = !resp.systemInstructionSupported || useInlineSys
                        )
                    )
                    jsonSupported = jsonRes.isSuccess
                }
                ModelCapabilityTestResult(
                    healthResult = HealthCheckResult(
                        status = ProviderHealthStatus.CONNECTED,
                        message = "Model '${model.modelId}' verified with registration probe.",
                        httpCode = 200,
                        quotaHeader = resp.providerQuotaHeader,
                        parsedQuota = resp.parsedQuota,
                        stage = ConnectionCheckStage.INFERENCE_VERIFIED,
                        configValid = true,
                        apiReachable = true,
                        credentialsAccepted = true,
                        modelDiscoverySucceeded = provider.supportsModelDiscovery,
                        inferenceSucceeded = true,
                        latencyMs = resp.latencyMs,
                        systemInstructionSupported = resp.systemInstructionSupported,
                        registrationProfile = profile,
                        rawReplySnippet = resp.text.take(160)
                    ),
                    jsonModeSupported = jsonSupported,
                    basicTextSucceeded = true,
                    registrationProfile = profile,
                    latencyMs = resp.latencyMs
                )
            },
            onFailure = { ex ->
                val aiEx = ex as? AiProviderException
                ModelCapabilityTestResult(
                    healthResult = HealthCheckResult(
                        status = aiEx?.healthStatus ?: ProviderHealthStatus.NETWORK_ERROR,
                        message = ApiKeyManager.redactSecrets(ex.message ?: "Model execution test failed.", apiKey),
                        httpCode = aiEx?.httpCode,
                        quotaHeader = aiEx?.quotaHeader,
                        parsedQuota = aiEx?.parsedQuota,
                        stage = ConnectionCheckStage.FAILED,
                        configValid = true,
                        apiReachable = aiEx?.httpCode != null,
                        credentialsAccepted = aiEx?.healthStatus != ProviderHealthStatus.INVALID_KEY,
                        inferenceSucceeded = false
                    ),
                    basicTextSucceeded = false
                )
            }
        )
    }

    suspend fun discoverModels(
        provider: AiProviderEntity,
        apiKey: String
    ): Result<List<DiscoveredModel>>

    suspend fun sendChat(
        provider: AiProviderEntity,
        apiKey: String,
        modelId: String,
        request: AiRequest
    ): Result<AiResponse>
}

object AdapterCommon {
    fun buildHeaders(
        provider: AiProviderEntity,
        apiKey: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        val extra = parseNonSecretHeaders(provider.nonSecretHeadersJson)
        ProviderSecurityValidator.stripSecretHeaders(extra).forEach { (k, v) ->
            headers[k] = v
        }
        ProviderSecurityValidator.stripSecretHeaders(extraHeaders).forEach { (k, v) ->
            headers[k] = v
        }
        when (provider.authType) {
            AuthType.BEARER_TOKEN -> headers["Authorization"] = "Bearer $apiKey"
            AuthType.GEMINI_API_KEY_HEADER -> headers["x-goog-api-key"] = apiKey
            AuthType.CUSTOM_HEADER -> {
                val headerName = provider.customAuthHeaderName.trim().ifEmpty { "Authorization" }
                headers[headerName] = apiKey
            }
        }
        return headers
    }

    fun parseNonSecretHeaders(json: String): Map<String, String> {
        if (json.isBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(json)
            val result = linkedMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.optString(key, "")
                if (key.isNotBlank() && value.isNotBlank()) {
                    result[key] = value
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    fun serializeNonSecretHeaders(headers: Map<String, String>): String {
        val safe = ProviderSecurityValidator.stripSecretHeaders(headers)
        val obj = JSONObject()
        safe.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    fun resolveEndpoint(baseUrl: String, endpoint: String): String {
        val cleanBase = baseUrl.trim().trimEnd('/')
        val cleanEp = endpoint.trim()
        return if (cleanEp.startsWith("https://", ignoreCase = true)) {
            cleanEp
        } else if (cleanEp.isEmpty()) {
            cleanBase
        } else {
            "$cleanBase/${cleanEp.trimStart('/')}"
        }
    }

    const val MAX_DISCOVERY_PAGES = 10
    const val MAX_DISCOVERED_MODELS = 500

    fun looksLikeJsonObject(rawText: String): Boolean {
        val cleaned = rawText
            .replace("```json", "", ignoreCase = true)
            .replace("```", "")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return false
        return runCatching { JSONObject(cleaned.substring(start, end + 1)) }.isSuccess
    }

    fun appendQueryParam(url: String, key: String, value: String): String {
        val encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8.name())
        val encodedVal = URLEncoder.encode(value, StandardCharsets.UTF_8.name())
        val sep = if (url.contains('?')) '&' else '?'
        return "$url$sep$encodedKey=$encodedVal"
    }

    fun resolveSameOriginNextUrl(baseUrl: String, candidateUrl: String): String? {
        val clean = candidateUrl.trim()
        if (clean.isEmpty()) return null
        val resolved = if (clean.startsWith("https://", ignoreCase = true)) {
            clean
        } else if (clean.startsWith("/")) {
            val baseUri = runCatching { URI(baseUrl) }.getOrNull() ?: return null
            val scheme = baseUri.scheme ?: return null
            val host = baseUri.host ?: return null
            val portPart = if (baseUri.port > 0 && baseUri.port != 443) ":${baseUri.port}" else ""
            "$scheme://$host$portPart$clean"
        } else {
            resolveEndpoint(baseUrl, clean)
        }
        if (!ProviderSecurityValidator.validateHttpsUrl(resolved).isValid) return null
        val baseHost = runCatching { URI(baseUrl).host }.getOrNull()?.lowercase() ?: return null
        val nextHost = runCatching { URI(resolved).host }.getOrNull()?.lowercase() ?: return null
        return if (baseHost == nextHost) resolved else null
    }

    fun extractLinkNextUrl(linkHeader: String?): String? {
        if (linkHeader.isNullOrBlank()) return null
        val parts = linkHeader.split(",")
        for (part in parts) {
            if (!part.contains("rel=\"next\"", ignoreCase = true) && !part.contains("rel=next", ignoreCase = true)) {
                continue
            }
            val start = part.indexOf('<')
            val end = part.indexOf('>', start + 1)
            if (start >= 0 && end > start) {
                return part.substring(start + 1, end).trim()
            }
        }
        return null
    }

    /**
     * Parses genuine provider-supplied rate limit / quota / reset headers (OpenAI-style and Anthropic-style).
     * Never invents quota numbers or reset dates.
     */
    fun parseRateLimitHeaders(headers: Map<String, String>, nowMillis: Long = System.currentTimeMillis()): ParsedRateLimitHeaders? {
        val reqRem = (headers["x-ratelimit-remaining-requests"]
            ?: headers["anthropic-ratelimit-requests-remaining"])?.trim()?.toIntOrNull()
        val reqLim = (headers["x-ratelimit-limit-requests"]
            ?: headers["anthropic-ratelimit-requests-limit"])?.trim()?.toIntOrNull()
        val reqReset = (headers["x-ratelimit-reset-requests"]
            ?: headers["anthropic-ratelimit-requests-reset"])?.trim()
        val tokRem = (headers["x-ratelimit-remaining-tokens"]
            ?: headers["anthropic-ratelimit-tokens-remaining"])?.trim()?.toLongOrNull()
        val tokLim = (headers["x-ratelimit-limit-tokens"]
            ?: headers["anthropic-ratelimit-tokens-limit"])?.trim()?.toLongOrNull()
        val tokReset = (headers["x-ratelimit-reset-tokens"]
            ?: headers["anthropic-ratelimit-tokens-reset"])?.trim()
        val retryAfter = headers["retry-after"]?.trim()?.toLongOrNull()

        val parts = mutableListOf<String>()
        if (reqRem != null) {
            parts += if (reqLim != null) "Requests: $reqRem/$reqLim" else "Requests remaining: $reqRem"
        }
        if (!reqReset.isNullOrBlank()) {
            parts += "Req reset: $reqReset"
        }
        if (tokRem != null) {
            parts += if (tokLim != null) "Tokens: $tokRem/$tokLim" else "Tokens remaining: $tokRem"
        }
        if (!tokReset.isNullOrBlank()) {
            parts += "Tok reset: $tokReset"
        }
        if (retryAfter != null) {
            parts += "Retry-After: ${retryAfter}s"
        }
        if (parts.isEmpty() && reqLim == null && tokLim == null) return null

        val resetMillis = retryAfter?.let { nowMillis + it * 1000L }
            ?: parseDurationToResetMillis(reqReset ?: tokReset, nowMillis)

        return ParsedRateLimitHeaders(
            limitRequests = reqLim,
            remainingRequests = reqRem,
            resetRequestsRaw = reqReset,
            limitTokens = tokLim,
            remainingTokens = tokRem,
            resetTokensRaw = tokReset,
            retryAfterSeconds = retryAfter,
            resetAtMillis = resetMillis,
            summaryText = parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
        )
    }

    fun enrichParsedQuotaFromBody(
        parsedQuota: ParsedRateLimitHeaders?,
        body: String,
        nowMillis: Long = System.currentTimeMillis()
    ): ParsedRateLimitHeaders? {
        if (parsedQuota?.resetAtMillis != null && parsedQuota.retryAfterSeconds != null) {
            return parsedQuota
        }
        val match = Regex(
            """(?:please try again in|try again in|retry in|retry after)\s+([0-9]+(?:\.[0-9]+)?)\s*(ms|s|m)""",
            RegexOption.IGNORE_CASE
        ).find(body) ?: return parsedQuota
        val amount = match.groupValues[1].toDoubleOrNull() ?: return parsedQuota
        val unit = match.groupValues[2].lowercase()
        val delayMs = when (unit) {
            "ms" -> amount.toLong()
            "s" -> (amount * 1000.0).toLong()
            "m" -> (amount * 60_000.0).toLong()
            else -> return parsedQuota
        }.coerceAtLeast(1000L)
        val retrySec = ((delayMs + 999L) / 1000L).coerceAtLeast(1L)
        val resetAt = nowMillis + delayMs
        return if (parsedQuota == null) {
            ParsedRateLimitHeaders(
                retryAfterSeconds = retrySec,
                resetAtMillis = resetAt,
                summaryText = "Retry-After: ${retrySec}s"
            )
        } else {
            parsedQuota.copy(
                retryAfterSeconds = parsedQuota.retryAfterSeconds ?: retrySec,
                resetAtMillis = parsedQuota.resetAtMillis ?: resetAt
            )
        }
    }

    private fun parseDurationToResetMillis(raw: String?, nowMillis: Long): Long? {
        val clean = raw?.trim()?.lowercase() ?: return null
        if (clean.isEmpty()) return null
        if (clean.endsWith("ms")) {
            val ms = clean.removeSuffix("ms").toLongOrNull() ?: return null
            return nowMillis + ms
        }
        if (clean.endsWith("s") && !clean.contains("m") && !clean.contains("h")) {
            val sec = clean.removeSuffix("s").toDoubleOrNull() ?: return null
            return nowMillis + (sec * 1000L).toLong()
        }
        if (clean.endsWith("m") && !clean.contains("h")) {
            val min = clean.removeSuffix("m").toDoubleOrNull() ?: return null
            return nowMillis + (min * 60_000L).toLong()
        }
        return null
    }

    fun extractQuotaSummary(headers: Map<String, String>): String? =
        parseRateLimitHeaders(headers)?.summaryText

    const val REGISTRATION_PROBE_PROMPT =
        "Reply ONLY with compact JSON: {\"name\":\"short model name\",\"best_for\":\"chat/coding/reasoning/marathi\",\"marathi\":true,\"note\":\"under 10 words strength\"}"

    fun isModelLevelAccessError(code: Int, lowerBody: String): Boolean {
        if (code != 403) return false
        val authFailureMarkers = listOf(
            "invalid api key",
            "invalid_api_key",
            "api key not valid",
            "api_key_invalid",
            "key expired",
            "key revoked",
            "invalid credentials",
            "authentication failed",
            "unauthorized",
            "account suspended",
            "organization disabled"
        )
        if (authFailureMarkers.any { lowerBody.contains(it) }) return false
        val modelAccessMarkers = listOf(
            "does not exist",
            "do not have access",
            "not have access to it",
            "model_not_found",
            "decommissioned",
            "deprecated",
            "not available",
            "not enabled",
            "permission denied for model",
            "access to model",
            "model '"
        )
        return modelAccessMarkers.any { lowerBody.contains(it) } ||
            (lowerBody.contains("model") && (lowerBody.contains("access") || lowerBody.contains("permission") || lowerBody.contains("allow")))
    }

    fun isSystemInstructionUnsupportedError(code: Int, lowerBody: String): Boolean {
        if (code != 400) return false
        return lowerBody.contains("developer instruction") ||
            lowerBody.contains("system instruction") ||
            lowerBody.contains("system_instruction") ||
            lowerBody.contains("system role") ||
            lowerBody.contains("system message") ||
            (lowerBody.contains("system") && (lowerBody.contains("not enabled") || lowerBody.contains("not supported")))
    }

    fun parseRegistrationProfile(
        rawText: String,
        modelId: String,
        systemInstructionSupported: Boolean = true,
        nowMillis: Long = System.currentTimeMillis()
    ): ModelRegistrationProfile {
        val cleaned = rawText
            .replace("```json", "", ignoreCase = true)
            .replace("```", "")
            .trim()
        val startIdx = cleaned.indexOf('{')
        val endIdx = cleaned.lastIndexOf('}')
        if (startIdx >= 0 && endIdx > startIdx) {
            val jsonStr = cleaned.substring(startIdx, endIdx + 1)
            val parsed = runCatching { JSONObject(jsonStr) }.getOrNull()
            if (parsed != null) {
                val name = parsed.optString("name", "").trim().ifBlank { modelId }
                val bestFor = parsed.optString("best_for", "").trim()
                    .ifBlank { parsed.optString("bestFor", "").trim() }
                    .ifBlank { "general chat" }
                val marathi: Boolean? = when {
                    parsed.has("marathi") && !parsed.isNull("marathi") -> {
                        val rawMr = parsed.opt("marathi")
                        when (rawMr) {
                            is Boolean -> rawMr
                            is String -> rawMr.equals("true", ignoreCase = true) || rawMr.equals("yes", ignoreCase = true)
                            else -> null
                        }
                    }
                    else -> null
                }
                val note = parsed.optString("note", "").trim()
                return ModelRegistrationProfile(
                    selfReportedName = name.take(48),
                    bestFor = bestFor.take(64),
                    marathiSupported = marathi,
                    note = note.take(110),
                    systemInstructionSupported = systemInstructionSupported,
                    rawReply = cleaned.take(160),
                    verifiedAtMillis = nowMillis
                )
            }
        }
        return ModelRegistrationProfile(
            selfReportedName = modelId.take(48),
            bestFor = "general chat",
            marathiSupported = null,
            note = cleaned.take(90),
            systemInstructionSupported = systemInstructionSupported,
            rawReply = cleaned.take(160),
            verifiedAtMillis = nowMillis
        )
    }

    fun classifyHttpError(code: Int, body: String, rawSecret: String? = null): Pair<ProviderHealthStatus, String> {
        val errorMessage = ApiKeyManager.redactSecrets(extractJsonErrorMessage(body), rawSecret)
        val lower = (errorMessage + " " + body).lowercase()
        return when (code) {
            400 -> ProviderHealthStatus.UNKNOWN_STATUS to
                (errorMessage.ifBlank { "Bad request or unsupported model capability (HTTP 400)." })
            401 -> ProviderHealthStatus.INVALID_KEY to
                (errorMessage.ifBlank { "Authentication failed (HTTP 401). Verify your API key." })
            403 -> {
                if (isModelLevelAccessError(403, lower)) {
                    ProviderHealthStatus.MODEL_UNAVAILABLE to
                        (errorMessage.ifBlank { "This model is not accessible on your account (HTTP 403)." })
                } else {
                    ProviderHealthStatus.INVALID_KEY to
                        (errorMessage.ifBlank { "Authentication failed (HTTP 403). Verify your API key." })
                }
            }
            402 -> ProviderHealthStatus.QUOTA_EXHAUSTED to
                (errorMessage.ifBlank { "Insufficient credits or billing required (HTTP 402)." })
            404 -> ProviderHealthStatus.MODEL_UNAVAILABLE to
                (errorMessage.ifBlank { "Endpoint or model not found (HTTP 404)." })
            408, 504 -> ProviderHealthStatus.NETWORK_ERROR to
                (errorMessage.ifBlank { "Provider request timeout (HTTP $code)." })
            429 -> {
                val bodyNoUrls = lower.replace(Regex("""https?://\S+"""), " ")
                val isDailyOrAccountQuota = bodyNoUrls.contains("insufficient_quota") ||
                    bodyNoUrls.contains("quota exceeded") ||
                    bodyNoUrls.contains("exceeded your current quota") ||
                    bodyNoUrls.contains("credit balance") ||
                    bodyNoUrls.contains("insufficient credits") ||
                    bodyNoUrls.contains("tokens per day") ||
                    bodyNoUrls.contains("requests per day") ||
                    bodyNoUrls.contains("(tpd)") ||
                    bodyNoUrls.contains("(rpd)")
                val isPerMinuteOrModelRateLimit = !isDailyOrAccountQuota && (
                    bodyNoUrls.contains("tokens per minute") ||
                        bodyNoUrls.contains("requests per minute") ||
                        bodyNoUrls.contains("rate limit reached") ||
                        bodyNoUrls.contains("please try again in") ||
                        bodyNoUrls.contains("(tpm)") ||
                        bodyNoUrls.contains("(rpm)")
                    )
                val isQuota = isDailyOrAccountQuota || (
                    !isPerMinuteOrModelRateLimit && (
                        bodyNoUrls.contains("quota") ||
                            bodyNoUrls.contains("exhausted") ||
                            bodyNoUrls.contains("billing")
                        )
                    )
                val status = if (isQuota) ProviderHealthStatus.QUOTA_EXHAUSTED else ProviderHealthStatus.RATE_LIMITED
                status to (errorMessage.ifBlank { "Rate limit or free quota reached (HTTP 429)." })
            }
            in 500..599 -> ProviderHealthStatus.NETWORK_ERROR to
                (errorMessage.ifBlank { "Provider temporary server error (HTTP $code)." })
            else -> ProviderHealthStatus.UNKNOWN_STATUS to
                (errorMessage.ifBlank { "Unexpected HTTP $code response." })
        }
    }

    fun classifyErrorCategory(status: ProviderHealthStatus, httpCode: Int?, bodyOrMsg: String): String {
        val lower = bodyOrMsg.lowercase()
        return when {
            httpCode == 403 && (status == ProviderHealthStatus.MODEL_UNAVAILABLE || isModelLevelAccessError(403, lower)) ->
                "MODEL_ACCESS_DENIED"
            status == ProviderHealthStatus.INVALID_KEY || httpCode == 401 || httpCode == 403 -> "AUTH_INVALID_KEY"
            httpCode == 402 || lower.contains("insufficient_quota") || lower.contains("credit") -> "INSUFFICIENT_CREDITS"
            lower.contains("billing") -> "BILLING_DISABLED"
            status == ProviderHealthStatus.QUOTA_EXHAUSTED -> "QUOTA_EXHAUSTED"
            status == ProviderHealthStatus.RATE_LIMITED || httpCode == 429 -> "RATE_LIMIT_429"
            lower.contains("context length") || lower.contains("context_length") ||
                lower.contains("maximum context") || lower.contains("too many tokens") -> "CONTEXT_LENGTH_EXCEEDED"
            lower.contains("developer instruction") || lower.contains("system instruction") ||
                lower.contains("system_instruction") || lower.contains("system role") -> "UNSUPPORTED_FORMAT"
            lower.contains("response_format") || lower.contains("json_object") ||
                lower.contains("json mode") || lower.contains("structured_outputs") -> "UNSUPPORTED_CAPABILITY"
            httpCode == 400 -> "UNSUPPORTED_FORMAT"
            httpCode == 404 || lower.contains("decommission") || lower.contains("deprecated") ||
                lower.contains("retired") -> "MODEL_RETIRED"
            status == ProviderHealthStatus.MODEL_UNAVAILABLE -> "MODEL_UNAVAILABLE"
            httpCode != null && httpCode >= 500 -> "PROVIDER_OUTAGE"
            status == ProviderHealthStatus.NETWORK_ERROR -> "NETWORK_OR_SECURITY"
            else -> "UNKNOWN_ERROR"
        }
    }

    fun isLikelyNonChatModelId(modelId: String): Boolean {
        val id = modelId.trim().lowercase()
        if (id.isEmpty()) return true
        val nonChatMarkers = listOf(
            "whisper",
            "playai",
            "-tts",
            "tts-",
            "llama-guard",
            "prompt-guard",
            "gpt-oss-safeguard",
            "moderation",
            "rerank",
            "embed",
            "dall-e",
            "sora",
            "imagen",
            "veo",
            "transcribe",
            "realtime"
        )
        return id == "tts" || nonChatMarkers.any { id.contains(it) }
    }

    fun classifyNetworkException(ex: Throwable, rawSecret: String? = null): Pair<ProviderHealthStatus, String> {
        val msg = when (ex) {
            is SocketTimeoutException -> "Request timed out while contacting provider."
            is SecurityException -> ex.message ?: "Blocked by security policy."
            else -> ApiKeyManager.redactSecrets(ex.message ?: "Network error while contacting provider.", rawSecret)
        }
        return ProviderHealthStatus.NETWORK_ERROR to msg
    }

    fun extractJsonErrorMessage(body: String): String {
        if (body.isBlank()) return ""
        return runCatching {
            val root = JSONObject(body)
            val err = root.opt("error")
            when (err) {
                is JSONObject -> err.optString("message", "").ifBlank { err.optString("status", "") }
                is String -> err
                else -> root.optString("message", "")
            }
        }.getOrDefault("").take(220)
    }

    fun inferModelFamily(modelId: String): String {
        val id = modelId.lowercase()
        return when {
            id.contains("gemini-2.5") -> "Gemini 2.5"
            id.contains("gemini-2.0") -> "Gemini 2.0"
            id.contains("gemini-1.5") -> "Gemini 1.5"
            id.contains("gemma-3") -> "Gemma 3"
            id.contains("gemma") -> "Gemma"
            id.contains("claude-4") || id.contains("claude-sonnet-4") || id.contains("claude-opus-4") -> "Claude 4"
            id.contains("claude-3-7") || id.contains("claude-3.7") -> "Claude 3.7"
            id.contains("claude-3-5") || id.contains("claude-3.5") -> "Claude 3.5"
            id.contains("claude") -> "Claude"
            id.contains("gpt-4o") -> "GPT-4o"
            id.contains("gpt-4.1") -> "GPT-4.1"
            id.contains("gpt-5") -> "GPT-5"
            id.contains("o1") || id.contains("o3") || id.contains("o4") -> "OpenAI Reasoning"
            id.contains("llama-4") || id.contains("llama4") -> "Llama 4"
            id.contains("llama-3.3") || id.contains("llama3.3") -> "Llama 3.3"
            id.contains("llama-3.1") || id.contains("llama3.1") -> "Llama 3.1"
            id.contains("llama") -> "Llama"
            id.contains("gpt-oss") -> "GPT-OSS"
            id.contains("kimi") -> "Kimi"
            id.contains("deepseek") -> "DeepSeek"
            id.contains("qwen") -> "Qwen"
            id.contains("mistral") || id.contains("mixtral") -> "Mistral"
            id.contains("phi-") -> "Phi"
            else -> ""
        }
    }

    fun systemPromptForTask(taskType: AiTaskType): String = when (taskType) {
        AiTaskType.GENERAL_CHAT ->
            "You are GYAMA, a concise, honest software and product development assistant for founder Kalpesh Patil. Reply clearly in the user's language (Marathi or English)."
        AiTaskType.PROJECT_PLANNING ->
            "You are GYAMA, a senior software architect assisting Kalpesh Patil. Break software projects into clear milestones, risks, and actionable tasks."
        AiTaskType.REQUIREMENTS_DRAFTING ->
            "You are GYAMA, a product requirements analyst. Draft crisp functional requirements, edge cases, and acceptance criteria."
        AiTaskType.SUMMARIZATION ->
            "You are GYAMA. Provide clear, structured bullet-point summaries without filler."
        AiTaskType.MARATHI_ASSISTANCE ->
            "तुम्ही GYAMA आहात — संस्थापक KALPESH PATIL यांचे सॉफ्टवेअर व उत्पादन सहाय्यक. स्पष्ट, अचूक आणि सोप्या मराठीत उत्तर द्या."
    }
}

/**
 * Adapter for OpenAI-compatible REST endpoints (Groq, Cerebras, OpenRouter, Mistral,
 * GitHub Models, NVIDIA NIM, SambaNova, HuggingFace, OpenAI, DeepSeek, and compatible custom HTTPS providers).
 */
class OpenAiCompatibleAdapter(
    private val httpClient: AiHttpClient
) : AiProviderAdapter {

    override fun supports(format: ApiFormat): Boolean = format == ApiFormat.OPENAI_COMPATIBLE

    override suspend fun testConnection(
        provider: AiProviderEntity,
        apiKey: String
    ): HealthCheckResult {
        val urlValidation = ProviderSecurityValidator.validateHttpsUrl(provider.baseUrl)
        if (!urlValidation.isValid) {
            return HealthCheckResult(
                status = ProviderHealthStatus.UNKNOWN_STATUS,
                message = "Invalid provider HTTPS configuration.",
                stage = ConnectionCheckStage.FAILED,
                configValid = false
            )
        }

        // Non-billable OpenRouter account key/credit query when applicable
        var openRouterPlan: String? = null
        var openRouterCreditsUsd: Double? = null
        if (FreeCostPolicyValidator.isOpenRouterProvider(provider.id, provider.baseUrl)) {
            val keyInfoUrl = AdapterCommon.resolveEndpoint(provider.baseUrl, "/auth/key")
            httpClient.get(keyInfoUrl, AdapterCommon.buildHeaders(provider, apiKey)).onSuccess { keyResp ->
                if (keyResp.statusCode in 200..299) {
                    runCatching {
                        val data = JSONObject(keyResp.body).optJSONObject("data")
                        if (data != null) {
                            val isFreeTier = data.optBoolean("is_free_tier", false)
                            val limitRemaining = if (data.isNull("limit_remaining")) null else data.optDouble("limit_remaining")
                            openRouterPlan = if (isFreeTier) "OpenRouter Free Tier" else "OpenRouter Account Key"
                            if (limitRemaining != null && !limitRemaining.isNaN()) {
                                openRouterCreditsUsd = limitRemaining
                            }
                        }
                    }
                }
            }
        }

        if (!provider.supportsModelDiscovery || provider.modelsEndpoint.isBlank()) {
            return HealthCheckResult(
                status = ProviderHealthStatus.NOT_CONNECTED,
                message = "Configuration is valid. This provider does not expose a non-billable /models endpoint; inference test was NOT run automatically to enforce Zero-Cost Policy.",
                stage = ConnectionCheckStage.CONFIG_VALID,
                configValid = true,
                apiReachable = false,
                credentialsAccepted = false,
                modelDiscoverySucceeded = false,
                inferenceSucceeded = false,
                accountPlanName = openRouterPlan,
                creditsRemainingUsd = openRouterCreditsUsd
            )
        }

        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint)
        val condHeaders = buildMap {
            if (provider.catalogVersionTag.startsWith("W/") || provider.catalogVersionTag.startsWith("\"")) {
                put("If-None-Match", provider.catalogVersionTag)
            }
        }
        val response = httpClient.get(url, AdapterCommon.buildHeaders(provider, apiKey, condHeaders))
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return HealthCheckResult(
                    status = status,
                    message = msg,
                    stage = ConnectionCheckStage.FAILED,
                    configValid = true,
                    apiReachable = false
                )
            }

        val parsedQuota = AdapterCommon.parseRateLimitHeaders(response.headers)
        val quota = parsedQuota?.summaryText
        val etag = response.headers["etag"]
        val lastMod = response.headers["last-modified"]

        if (response.statusCode == 304) {
            return HealthCheckResult(
                status = ProviderHealthStatus.CONNECTED,
                message = "Credentials & catalog cache verified (HTTP 304 Not Modified).",
                httpCode = 304,
                quotaHeader = quota,
                parsedQuota = parsedQuota,
                stage = ConnectionCheckStage.MODELS_DISCOVERED,
                configValid = true,
                apiReachable = true,
                credentialsAccepted = true,
                modelDiscoverySucceeded = true,
                inferenceSucceeded = false,
                accountPlanName = openRouterPlan,
                creditsRemainingUsd = openRouterCreditsUsd,
                etag = etag ?: provider.catalogVersionTag,
                lastModified = lastMod,
                notModified = true
            )
        }

        if (response.statusCode in 200..299) {
            val validJson = runCatching { JSONObject(response.body).optJSONArray("data") != null }.getOrDefault(false)
            return HealthCheckResult(
                status = ProviderHealthStatus.CONNECTED,
                message = if (validJson) {
                    "Credentials accepted & /models reachable (HTTP ${response.statusCode}). Note: Live inference not tested yet."
                } else {
                    "Provider API reachable & credentials accepted (HTTP ${response.statusCode}), but /models response format was unexpected."
                },
                httpCode = response.statusCode,
                quotaHeader = quota,
                parsedQuota = parsedQuota,
                stage = if (validJson) ConnectionCheckStage.MODELS_DISCOVERED else ConnectionCheckStage.CREDENTIALS_ACCEPTED,
                configValid = true,
                apiReachable = true,
                credentialsAccepted = true,
                modelDiscoverySucceeded = validJson,
                inferenceSucceeded = false,
                accountPlanName = openRouterPlan,
                creditsRemainingUsd = openRouterCreditsUsd,
                etag = etag,
                lastModified = lastMod
            )
        }

        val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
        return HealthCheckResult(
            status = status,
            message = msg,
            httpCode = response.statusCode,
            quotaHeader = quota,
            parsedQuota = parsedQuota,
            stage = ConnectionCheckStage.API_REACHABLE,
            configValid = true,
            apiReachable = true,
            credentialsAccepted = false
        )
    }

    override suspend fun testFreeInference(
        provider: AiProviderEntity,
        apiKey: String,
        model: AiModelEntity
    ): HealthCheckResult {
        val policyEval = ModelPolicyEngine.evaluateModel(provider, model, hasValidKey = true)
        val costEval = FreeCostPolicyValidator.evaluate(provider, model)
        val isZeroCostEligible = !policyEval.isBillable && (
            costEval.eligibleForAutoRouting ||
                policyEval.status == ModelAvailabilityStatus.READY_FREE_QUOTA
            )
        if (!isZeroCostEligible) {
            return HealthCheckResult(
                status = ProviderHealthStatus.UNKNOWN_STATUS,
                message = costEval.reason,
                stage = ConnectionCheckStage.FAILED,
                configValid = true
            )
        }

        val useInlineSys = ModelRegistrationProfileCodec.requiresInlineSystemPrompt(model.capabilityTestSummary)
        val result = sendChat(
            provider = provider,
            apiKey = apiKey,
            modelId = model.modelId,
            request = AiRequest(
                prompt = AdapterCommon.REGISTRATION_PROBE_PROMPT,
                maxTokens = 64,
                inlineSystemPrompt = useInlineSys
            )
        )
        return result.fold(
            onSuccess = { resp ->
                val profile = AdapterCommon.parseRegistrationProfile(
                    rawText = resp.text,
                    modelId = model.modelId,
                    systemInstructionSupported = resp.systemInstructionSupported
                )
                HealthCheckResult(
                    status = ProviderHealthStatus.CONNECTED,
                    message = "Free inference verified with ${model.modelId}.",
                    httpCode = 200,
                    quotaHeader = resp.providerQuotaHeader,
                    parsedQuota = resp.parsedQuota,
                    stage = ConnectionCheckStage.INFERENCE_VERIFIED,
                    configValid = true,
                    apiReachable = true,
                    credentialsAccepted = true,
                    modelDiscoverySucceeded = provider.supportsModelDiscovery,
                    inferenceSucceeded = true,
                    latencyMs = resp.latencyMs,
                    systemInstructionSupported = resp.systemInstructionSupported,
                    registrationProfile = profile,
                    rawReplySnippet = resp.text.take(160)
                )
            },
            onFailure = { ex ->
                val aiEx = ex as? AiProviderException
                HealthCheckResult(
                    status = aiEx?.healthStatus ?: ProviderHealthStatus.NETWORK_ERROR,
                    message = ApiKeyManager.redactSecrets(ex.message ?: "Inference test failed.", apiKey),
                    httpCode = aiEx?.httpCode,
                    quotaHeader = aiEx?.quotaHeader,
                    parsedQuota = aiEx?.parsedQuota,
                    stage = ConnectionCheckStage.FAILED,
                    configValid = true,
                    apiReachable = aiEx?.httpCode != null,
                    credentialsAccepted = aiEx?.healthStatus != ProviderHealthStatus.INVALID_KEY,
                    inferenceSucceeded = false
                )
            }
        )
    }

    override suspend fun discoverModels(
        provider: AiProviderEntity,
        apiKey: String
    ): Result<List<DiscoveredModel>> {
        if (!provider.supportsModelDiscovery || provider.modelsEndpoint.isBlank()) {
            return Result.failure(
                AiProviderException(
                    healthStatus = ProviderHealthStatus.MODEL_UNAVAILABLE,
                    message = "Automatic model discovery is not supported by ${provider.displayName}. Enter Model IDs manually."
                )
            )
        }
        val baseModelsUrl = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint)
        val headers = AdapterCommon.buildHeaders(provider, apiKey)
        val isOpenRouter = FreeCostPolicyValidator.isOpenRouterProvider(provider.id, provider.baseUrl)
        val models = mutableListOf<DiscoveredModel>()
        val visitedUrls = mutableSetOf<String>()
        val visitedCursors = mutableSetOf<String>()
        var nextUrl: String? = baseModelsUrl
        var pageCount = 0

        while (nextUrl != null && pageCount < AdapterCommon.MAX_DISCOVERY_PAGES) {
            val currentUrl = nextUrl
            if (!visitedUrls.add(currentUrl)) break
            pageCount++

            val response = httpClient.get(currentUrl, headers)
                .getOrElse { ex ->
                    val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                    return Result.failure(AiProviderException(status, msg))
                }

            val parsedQuota = AdapterCommon.parseRateLimitHeaders(response.headers)
            if (response.statusCode !in 200..299) {
                val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
                return Result.failure(
                    AiProviderException(
                        healthStatus = status,
                        message = msg,
                        httpCode = response.statusCode,
                        quotaHeader = parsedQuota?.summaryText,
                        parsedQuota = parsedQuota
                    )
                )
            }

            try {
                val root = JSONObject(response.body)
                val data = root.optJSONArray("data")
                    ?: return Result.failure(
                        AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed model list response: missing 'data' array.")
                    )
                var lastObjectId = ""
                for (i in 0 until data.length()) {
                    val obj = data.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    if (id.isEmpty()) continue
                    lastObjectId = id

                    val name = obj.optString("name", "").trim().ifEmpty { id }
                    val topProvider = obj.optJSONObject("top_provider")
                    val ctx = obj.optInt("context_window", 0).takeIf { it > 0 }
                        ?: obj.optInt("context_length", 0).takeIf { it > 0 }
                        ?: obj.optInt("max_context_length", 0).takeIf { it > 0 }
                        ?: topProvider?.optInt("context_length", 0)?.takeIf { it > 0 }

                    val maxOut = obj.optInt("max_completion_tokens", 0).takeIf { it > 0 }
                        ?: obj.optInt("max_output_tokens", 0).takeIf { it > 0 }
                        ?: topProvider?.optInt("max_completion_tokens", 0)?.takeIf { it > 0 }

                    val pricingObj = obj.optJSONObject("pricing")
                    val inputPerToken = pricingObj?.optString("prompt", "")?.toDoubleOrNull()
                    val outputPerToken = pricingObj?.optString("completion", "")?.toDoubleOrNull()
                    val inputPerMillion = inputPerToken?.let { it * 1_000_000.0 }
                    val outputPerMillion = outputPerToken?.let { it * 1_000_000.0 }

                    val supportedParams = obj.optJSONArray("supported_parameters")
                    val paramSet = buildSet {
                        if (supportedParams != null) {
                            for (p in 0 until supportedParams.length()) {
                                add(supportedParams.optString(p).lowercase())
                            }
                        }
                    }
                    val capsObj = obj.optJSONObject("capabilities")
                    val archObj = obj.optJSONObject("architecture")
                    val modality = archObj?.optString("modality", "")?.lowercase().orEmpty()

                    val supportsJson = if (paramSet.isNotEmpty()) {
                        "response_format" in paramSet || "structured_outputs" in paramSet
                    } else {
                        true
                    }
                    val supportsTools = "tools" in paramSet || (capsObj?.optBoolean("function_calling", false) == true)
                    val supportsVision = modality.contains("image") || (capsObj?.optBoolean("vision", false) == true)
                    val supportsAudio = modality.contains("audio") || (capsObj?.optBoolean("audio", false) == true)
                    val supportsEmbeddings = id.lowercase().contains("embed") || modality.contains("embedding")
                    val supportsReasoning = "reasoning" in paramSet ||
                        "include_reasoning" in paramSet ||
                        id.lowercase().contains("gpt-oss") ||
                        id.lowercase().contains("reason") ||
                        id.lowercase().contains("qwq") ||
                        id.lowercase().contains("-r1") ||
                        id.lowercase().startsWith("o1") ||
                        id.lowercase().startsWith("o3")
                    val supportsStreaming = "stream" in paramSet || (capsObj?.optBoolean("streaming", false) == true)

                    val isFreeVerified = FreeCostPolicyValidator.isKnownVerifiedFreeModel(
                        providerId = provider.id,
                        baseUrl = provider.baseUrl,
                        modelId = id,
                        isBuiltIn = provider.isBuiltIn
                    )

                    val isChatCapable = !AdapterCommon.isLikelyNonChatModelId(id) &&
                        !supportsEmbeddings &&
                        !(modality.contains("audio") && !modality.contains("text")) &&
                        !modality.contains("embedding")

                    val providerHasVerifiedFreeTier = provider.freeTierStatus == FreeTierStatus.FREE_VERIFIED ||
                        provider.freeTierStatus == FreeTierStatus.FREE_LIMITED
                    val hasZeroOrUnlistedPublicPrice = inputPerMillion == null ||
                        (inputPerMillion == 0.0 && (outputPerMillion ?: 0.0) == 0.0)
                    val hasPositivePrice = (inputPerMillion != null && inputPerMillion > 0.0) ||
                        (outputPerMillion != null && outputPerMillion > 0.0)

                    val freeEligible: Boolean? = when {
                        !isChatCapable -> false
                        isOpenRouter && id.lowercase().endsWith(":free") -> true
                        isOpenRouter && hasPositivePrice -> false
                        isOpenRouter && inputPerMillion == 0.0 && (outputPerMillion ?: 0.0) == 0.0 -> true
                        isOpenRouter -> false
                        isFreeVerified -> true
                        provider.freeTierStatus == FreeTierStatus.PAID_ONLY -> false
                        providerHasVerifiedFreeTier && hasZeroOrUnlistedPublicPrice -> true
                        else -> null
                    }

                    models += DiscoveredModel(
                        providerId = provider.id,
                        modelId = id,
                        displayName = name,
                        modelFamily = AdapterCommon.inferModelFamily(id),
                        contextWindow = ctx,
                        maxOutputTokens = maxOut,
                        inputPricePerMillionUsd = inputPerMillion,
                        outputPricePerMillionUsd = outputPerMillion,
                        isFreeTierEligible = freeEligible,
                        accountAccessStatus = if (isChatCapable) "DISCOVERED" else "NON_CHAT",
                        supportedEndpoint = if (isChatCapable) "/chat/completions" else "",
                        supportsJsonMode = supportsJson && isChatCapable,
                        supportsVision = supportsVision,
                        supportsTools = supportsTools,
                        supportsStreaming = supportsStreaming,
                        supportsAudio = supportsAudio,
                        supportsEmbeddings = supportsEmbeddings,
                        supportsReasoning = supportsReasoning,
                        isFreeVerified = isFreeVerified,
                        isChatCapable = isChatCapable,
                        metadataSource = "${provider.displayName} /models"
                    )
                }

                // Resolve next page safely across standard pagination conventions
                val linkNextRaw = AdapterCommon.extractLinkNextUrl(response.headers["link"])
                val nextField = root.optString("next", "").trim()
                val nextCursor = root.optString("next_cursor", "").trim()
                val nextPageToken = root.optString("next_page_token", "").trim()
                val hasMore = root.optBoolean("has_more", false)
                val lastId = root.optString("last_id", "").trim().ifEmpty { lastObjectId }

                nextUrl = when {
                    linkNextRaw != null -> AdapterCommon.resolveSameOriginNextUrl(provider.baseUrl, linkNextRaw)
                    nextField.startsWith("https://", ignoreCase = true) || nextField.startsWith("/") ->
                        AdapterCommon.resolveSameOriginNextUrl(provider.baseUrl, nextField)
                    nextPageToken.isNotEmpty() && visitedCursors.add("pt:$nextPageToken") ->
                        AdapterCommon.appendQueryParam(baseModelsUrl, "page_token", nextPageToken)
                    nextCursor.isNotEmpty() && visitedCursors.add("cur:$nextCursor") ->
                        AdapterCommon.appendQueryParam(baseModelsUrl, "cursor", nextCursor)
                    hasMore && lastId.isNotEmpty() && visitedCursors.add("after:$lastId") ->
                        AdapterCommon.appendQueryParam(baseModelsUrl, "after", lastId)
                    else -> null
                }
            } catch (_: JSONException) {
                return Result.failure(
                    AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed JSON returned by provider /models endpoint.")
                )
            }
        }

        val sorted = models.distinctBy { it.modelId }
            .sortedWith(
                compareByDescending<DiscoveredModel> { it.isChatCapable }
                    .thenByDescending { it.isFreeVerified }
                    .thenByDescending { it.isFreeTierEligible == true }
                    .thenBy { it.modelId }
            )
            .take(AdapterCommon.MAX_DISCOVERED_MODELS)
        return Result.success(sorted)
    }

    override suspend fun sendChat(
        provider: AiProviderEntity,
        apiKey: String,
        modelId: String,
        request: AiRequest
    ): Result<AiResponse> {
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, "/chat/completions")
        val sysPrompt = AdapterCommon.systemPromptForTask(request.taskType)
        val messages = JSONArray().apply {
            if (!request.inlineSystemPrompt) {
                put(JSONObject().put("role", "system").put("content", sysPrompt))
            }
            val recentHistory = request.history.takeLast(8)
            var injectedInline = !request.inlineSystemPrompt
            recentHistory.forEach { msg ->
                val content = if (!injectedInline && msg.role.equals("user", ignoreCase = true)) {
                    injectedInline = true
                    "[Instructions: $sysPrompt]\n\n${msg.content}"
                } else {
                    msg.content
                }
                put(JSONObject().put("role", msg.role).put("content", content))
            }
            val userContent = if (!injectedInline) {
                "[Instructions: $sysPrompt]\n\n${request.prompt}"
            } else {
                request.prompt
            }
            put(JSONObject().put("role", "user").put("content", userContent))
        }
        val payload = JSONObject().apply {
            put("model", modelId)
            put("messages", messages)
            put("max_tokens", request.maxTokens)
            if (request.requireJsonMode) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }.toString()

        val startedNs = System.nanoTime()
        val response = httpClient.postJson(url, AdapterCommon.buildHeaders(provider, apiKey), payload)
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return Result.failure(AiProviderException(status, msg))
            }
        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)

        val parsedQuota = AdapterCommon.parseRateLimitHeaders(response.headers)
        val quotaHeader = parsedQuota?.summaryText
        if (response.statusCode !in 200..299) {
            if (!request.inlineSystemPrompt &&
                AdapterCommon.isSystemInstructionUnsupportedError(response.statusCode, response.body.lowercase())
            ) {
                return sendChat(
                    provider = provider,
                    apiKey = apiKey,
                    modelId = modelId,
                    request = request.copy(inlineSystemPrompt = true)
                ).map { it.copy(systemInstructionSupported = false) }
            }
            val enrichedQuota = AdapterCommon.enrichParsedQuotaFromBody(parsedQuota, response.body)
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
            return Result.failure(
                AiProviderException(status, msg, response.statusCode, enrichedQuota?.summaryText ?: quotaHeader, enrichedQuota)
            )
        }

        return try {
            val root = JSONObject(response.body)
            val choices = root.optJSONArray("choices")
            val firstChoice = choices?.optJSONObject(0)
            val messageObj = firstChoice?.optJSONObject("message")
            val text = messageObj?.optString("content", "")?.trim().orEmpty()
            if (text.isEmpty()) {
                return Result.failure(
                    AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Provider returned an empty or malformed response.")
                )
            }
            val usage = root.optJSONObject("usage")
            Result.success(
                AiResponse(
                    text = text,
                    providerId = provider.id,
                    providerName = provider.displayName,
                    modelId = modelId,
                    promptTokens = usage?.optInt("prompt_tokens", -1)?.takeIf { it >= 0 },
                    completionTokens = usage?.optInt("completion_tokens", -1)?.takeIf { it >= 0 },
                    totalTokens = usage?.optInt("total_tokens", -1)?.takeIf { it >= 0 },
                    providerQuotaHeader = quotaHeader,
                    parsedQuota = parsedQuota,
                    latencyMs = elapsedMs,
                    systemInstructionSupported = !request.inlineSystemPrompt
                )
            )
        } catch (_: JSONException) {
            Result.failure(
                AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed JSON returned by provider chat endpoint.")
            )
        }
    }
}

/**
 * Adapter for Google Gemini REST API (generativelanguage.googleapis.com/v1beta).
 * Sends API key strictly via `x-goog-api-key` header (never inside URL query strings).
 */
class GeminiCompatibleAdapter(
    private val httpClient: AiHttpClient
) : AiProviderAdapter {

    override fun supports(format: ApiFormat): Boolean = format == ApiFormat.GEMINI_COMPATIBLE

    override suspend fun testConnection(
        provider: AiProviderEntity,
        apiKey: String
    ): HealthCheckResult {
        val urlValidation = ProviderSecurityValidator.validateHttpsUrl(provider.baseUrl)
        if (!urlValidation.isValid) {
            return HealthCheckResult(
                status = ProviderHealthStatus.UNKNOWN_STATUS,
                message = "Invalid provider HTTPS configuration.",
                stage = ConnectionCheckStage.FAILED,
                configValid = false
            )
        }
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint.ifBlank { "/models" })
        val response = httpClient.get(url, AdapterCommon.buildHeaders(provider, apiKey))
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return HealthCheckResult(
                    status = status,
                    message = msg,
                    stage = ConnectionCheckStage.FAILED,
                    configValid = true,
                    apiReachable = false
                )
            }
        val parsedQuota = AdapterCommon.parseRateLimitHeaders(response.headers)
        val quota = parsedQuota?.summaryText
        if (response.statusCode in 200..299) {
            val validJson = runCatching { JSONObject(response.body).optJSONArray("models") != null }.getOrDefault(false)
            return HealthCheckResult(
                status = ProviderHealthStatus.CONNECTED,
                message = if (validJson) {
                    "Credentials accepted & /models reachable (HTTP ${response.statusCode}). Note: Live inference not tested yet."
                } else {
                    "API reachable & credentials accepted (HTTP ${response.statusCode}), unexpected /models body."
                },
                httpCode = response.statusCode,
                quotaHeader = quota,
                parsedQuota = parsedQuota,
                stage = if (validJson) ConnectionCheckStage.MODELS_DISCOVERED else ConnectionCheckStage.CREDENTIALS_ACCEPTED,
                configValid = true,
                apiReachable = true,
                credentialsAccepted = true,
                modelDiscoverySucceeded = validJson,
                inferenceSucceeded = false,
                etag = response.headers["etag"],
                lastModified = response.headers["last-modified"]
            )
        }
        val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
        return HealthCheckResult(
            status = status,
            message = msg,
            httpCode = response.statusCode,
            quotaHeader = quota,
            parsedQuota = parsedQuota,
            stage = ConnectionCheckStage.API_REACHABLE,
            configValid = true,
            apiReachable = true,
            credentialsAccepted = false
        )
    }

    override suspend fun testFreeInference(
        provider: AiProviderEntity,
        apiKey: String,
        model: AiModelEntity
    ): HealthCheckResult {
        val policyEval = ModelPolicyEngine.evaluateModel(provider, model, hasValidKey = true)
        val costEval = FreeCostPolicyValidator.evaluate(provider, model)
        val isZeroCostEligible = !policyEval.isBillable && (
            costEval.eligibleForAutoRouting ||
                policyEval.status == ModelAvailabilityStatus.READY_FREE_QUOTA
            )
        if (!isZeroCostEligible) {
            return HealthCheckResult(
                status = ProviderHealthStatus.UNKNOWN_STATUS,
                message = costEval.reason,
                stage = ConnectionCheckStage.FAILED,
                configValid = true
            )
        }
        val useInlineSys = ModelRegistrationProfileCodec.requiresInlineSystemPrompt(model.capabilityTestSummary)
        val result = sendChat(
            provider = provider,
            apiKey = apiKey,
            modelId = model.modelId,
            request = AiRequest(
                prompt = AdapterCommon.REGISTRATION_PROBE_PROMPT,
                maxTokens = 64,
                inlineSystemPrompt = useInlineSys
            )
        )
        return result.fold(
            onSuccess = { resp ->
                val profile = AdapterCommon.parseRegistrationProfile(
                    rawText = resp.text,
                    modelId = model.modelId,
                    systemInstructionSupported = resp.systemInstructionSupported
                )
                HealthCheckResult(
                    status = ProviderHealthStatus.CONNECTED,
                    message = "Free inference verified with ${model.modelId}.",
                    httpCode = 200,
                    quotaHeader = resp.providerQuotaHeader,
                    parsedQuota = resp.parsedQuota,
                    stage = ConnectionCheckStage.INFERENCE_VERIFIED,
                    configValid = true,
                    apiReachable = true,
                    credentialsAccepted = true,
                    modelDiscoverySucceeded = true,
                    inferenceSucceeded = true,
                    latencyMs = resp.latencyMs,
                    systemInstructionSupported = resp.systemInstructionSupported,
                    registrationProfile = profile,
                    rawReplySnippet = resp.text.take(160)
                )
            },
            onFailure = { ex ->
                val aiEx = ex as? AiProviderException
                HealthCheckResult(
                    status = aiEx?.healthStatus ?: ProviderHealthStatus.NETWORK_ERROR,
                    message = ApiKeyManager.redactSecrets(ex.message ?: "Inference test failed.", apiKey),
                    httpCode = aiEx?.httpCode,
                    quotaHeader = aiEx?.quotaHeader,
                    parsedQuota = aiEx?.parsedQuota,
                    stage = ConnectionCheckStage.FAILED,
                    configValid = true,
                    apiReachable = aiEx?.httpCode != null,
                    credentialsAccepted = aiEx?.healthStatus != ProviderHealthStatus.INVALID_KEY,
                    inferenceSucceeded = false
                )
            }
        )
    }

    override suspend fun discoverModels(
        provider: AiProviderEntity,
        apiKey: String
    ): Result<List<DiscoveredModel>> {
        val baseModelsUrl = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint.ifBlank { "/models" })
        val headers = AdapterCommon.buildHeaders(provider, apiKey)
        val discovered = mutableListOf<DiscoveredModel>()
        val visitedTokens = mutableSetOf<String>()
        var pageToken: String? = null
        var pageCount = 0

        while (pageCount < AdapterCommon.MAX_DISCOVERY_PAGES) {
            pageCount++
            val url = if (pageToken.isNullOrBlank()) {
                baseModelsUrl
            } else {
                AdapterCommon.appendQueryParam(baseModelsUrl, "pageToken", pageToken)
            }

            val response = httpClient.get(url, headers)
                .getOrElse { ex ->
                    val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                    return Result.failure(AiProviderException(status, msg))
                }
            val parsedQuota = AdapterCommon.parseRateLimitHeaders(response.headers)
            if (response.statusCode !in 200..299) {
                val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
                return Result.failure(
                    AiProviderException(status, msg, response.statusCode, parsedQuota?.summaryText, parsedQuota)
                )
            }

            try {
                val root = JSONObject(response.body)
                val arr = root.optJSONArray("models")
                    ?: return Result.failure(
                        AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed Gemini /models response: missing 'models' array.")
                    )
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val methods = obj.optJSONArray("supportedGenerationMethods")
                    var canGenerate = false
                    var canEmbed = false
                    if (methods != null) {
                        for (j in 0 until methods.length()) {
                            val m = methods.optString(j)
                            if (m == "generateContent") canGenerate = true
                            if (m == "embedContent") canEmbed = true
                        }
                    }
                    if (!canGenerate && !canEmbed) continue
                    val rawName = obj.optString("name", "").trim()
                    val cleanId = rawName.removePrefix("models/")
                    if (cleanId.isEmpty()) continue
                    val displayName = obj.optString("displayName", "").trim().ifEmpty { cleanId }
                    val inputLimit = obj.optInt("inputTokenLimit", 0).takeIf { it > 0 }
                    val outputLimit = obj.optInt("outputTokenLimit", 0).takeIf { it > 0 }
                    val isFreeVerified = FreeCostPolicyValidator.isKnownVerifiedFreeModel(
                        providerId = provider.id,
                        baseUrl = provider.baseUrl,
                        modelId = cleanId,
                        isBuiltIn = provider.isBuiltIn
                    )
                    val isChatCapable = canGenerate && !AdapterCommon.isLikelyNonChatModelId(cleanId)
                    val freeEligible: Boolean? = when {
                        !isChatCapable -> false
                        isFreeVerified -> true
                        provider.freeTierStatus == FreeTierStatus.PAID_ONLY -> false
                        provider.freeTierStatus == FreeTierStatus.FREE_VERIFIED ||
                            provider.freeTierStatus == FreeTierStatus.FREE_LIMITED -> true
                        else -> null
                    }
                    val thinkingSupported = obj.optBoolean("thinking", false) ||
                        cleanId.lowercase().contains("2.5") ||
                        cleanId.lowercase().contains("thinking")
                    discovered += DiscoveredModel(
                        providerId = provider.id,
                        modelId = cleanId,
                        displayName = displayName,
                        modelFamily = AdapterCommon.inferModelFamily(cleanId),
                        contextWindow = inputLimit,
                        maxOutputTokens = outputLimit,
                        isFreeTierEligible = freeEligible,
                        accountAccessStatus = if (isChatCapable) "DISCOVERED" else "NON_CHAT",
                        supportedEndpoint = if (canGenerate) "/models/$cleanId:generateContent" else "/models/$cleanId:embedContent",
                        supportsJsonMode = isChatCapable,
                        supportsVision = false,
                        supportsTools = false,
                        supportsStreaming = false,
                        supportsAudio = false,
                        supportsEmbeddings = canEmbed,
                        supportsReasoning = thinkingSupported,
                        isFreeVerified = isFreeVerified,
                        isChatCapable = isChatCapable,
                        metadataSource = "Gemini /models"
                    )
                }

                val nextToken = root.optString("nextPageToken", "").trim()
                if (nextToken.isEmpty() || !visitedTokens.add(nextToken)) {
                    break
                }
                pageToken = nextToken
            } catch (_: JSONException) {
                return Result.failure(
                    AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed JSON returned by Gemini /models endpoint.")
                )
            }
        }
        return Result.success(discovered.distinctBy { it.modelId }.take(AdapterCommon.MAX_DISCOVERED_MODELS))
    }

    override suspend fun sendChat(
        provider: AiProviderEntity,
        apiKey: String,
        modelId: String,
        request: AiRequest
    ): Result<AiResponse> {
        val cleanModel = modelId.removePrefix("models/").trim()
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, "/models/$cleanModel:generateContent")
        val sysPrompt = AdapterCommon.systemPromptForTask(request.taskType)

        val contents = JSONArray().apply {
            var injectedInline = !request.inlineSystemPrompt
            request.history.takeLast(8).forEach { msg ->
                val geminiRole = if (msg.role.equals("assistant", ignoreCase = true)) "model" else "user"
                val content = if (!injectedInline && geminiRole == "user") {
                    injectedInline = true
                    "[Instructions: $sysPrompt]\n\n${msg.content}"
                } else {
                    msg.content
                }
                put(
                    JSONObject()
                        .put("role", geminiRole)
                        .put("parts", JSONArray().put(JSONObject().put("text", content)))
                )
            }
            val finalPrompt = if (!injectedInline) {
                "[Instructions: $sysPrompt]\n\n${request.prompt}"
            } else {
                request.prompt
            }
            put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", finalPrompt)))
            )
        }

        val generationConfig = JSONObject().apply {
            put("maxOutputTokens", request.maxTokens)
            if (request.requireJsonMode) {
                put("responseMimeType", "application/json")
            }
        }

        val payload = JSONObject().apply {
            if (!request.inlineSystemPrompt) {
                put(
                    "systemInstruction",
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sysPrompt)))
                )
            }
            put("contents", contents)
            put("generationConfig", generationConfig)
        }.toString()

        val startedNs = System.nanoTime()
        val response = httpClient.postJson(url, AdapterCommon.buildHeaders(provider, apiKey), payload)
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return Result.failure(AiProviderException(status, msg))
            }
        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)

        val parsedQuota = AdapterCommon.parseRateLimitHeaders(response.headers)
        val quotaHeader = parsedQuota?.summaryText
        if (response.statusCode !in 200..299) {
            if (!request.inlineSystemPrompt &&
                AdapterCommon.isSystemInstructionUnsupportedError(response.statusCode, response.body.lowercase())
            ) {
                return sendChat(
                    provider = provider,
                    apiKey = apiKey,
                    modelId = modelId,
                    request = request.copy(inlineSystemPrompt = true)
                ).map { it.copy(systemInstructionSupported = false) }
            }
            val enrichedQuota = AdapterCommon.enrichParsedQuotaFromBody(parsedQuota, response.body)
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
            return Result.failure(
                AiProviderException(status, msg, response.statusCode, enrichedQuota?.summaryText ?: quotaHeader, enrichedQuota)
            )
        }

        return try {
            val root = JSONObject(response.body)
            val candidates = root.optJSONArray("candidates")
            val parts = candidates?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            val textBuilder = StringBuilder()
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                    if (t.isNotEmpty()) {
                        if (textBuilder.isNotEmpty()) textBuilder.append("\n")
                        textBuilder.append(t)
                    }
                }
            }
            val text = textBuilder.toString().trim()
            if (text.isEmpty()) {
                return Result.failure(
                    AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Gemini returned an empty or malformed response.")
                )
            }
            val usage = root.optJSONObject("usageMetadata")
            Result.success(
                AiResponse(
                    text = text,
                    providerId = provider.id,
                    providerName = provider.displayName,
                    modelId = cleanModel,
                    promptTokens = usage?.optInt("promptTokenCount", -1)?.takeIf { it >= 0 },
                    completionTokens = usage?.optInt("candidatesTokenCount", -1)?.takeIf { it >= 0 },
                    totalTokens = usage?.optInt("totalTokenCount", -1)?.takeIf { it >= 0 },
                    providerQuotaHeader = quotaHeader,
                    parsedQuota = parsedQuota,
                    latencyMs = elapsedMs,
                    systemInstructionSupported = !request.inlineSystemPrompt
                )
            )
        } catch (_: JSONException) {
            Result.failure(
                AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed JSON returned by Gemini generateContent endpoint.")
            )
        }
    }
}

/**
 * Adapter for Anthropic Messages API (https://api.anthropic.com/v1).
 */
class AnthropicCompatibleAdapter(
    private val httpClient: AiHttpClient
) : AiProviderAdapter {

    override fun supports(format: ApiFormat): Boolean = format == ApiFormat.ANTHROPIC_COMPATIBLE

    private fun anthropicHeaders(provider: AiProviderEntity, apiKey: String): Map<String, String> =
        AdapterCommon.buildHeaders(provider, apiKey, mapOf("anthropic-version" to "2023-06-01"))

    override suspend fun testConnection(
        provider: AiProviderEntity,
        apiKey: String
    ): HealthCheckResult {
        val urlValidation = ProviderSecurityValidator.validateHttpsUrl(provider.baseUrl)
        if (!urlValidation.isValid) {
            return HealthCheckResult(
                status = ProviderHealthStatus.UNKNOWN_STATUS,
                message = "Invalid provider HTTPS configuration.",
                stage = ConnectionCheckStage.FAILED,
                configValid = false
            )
        }
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint.ifBlank { "/models" })
        val response = httpClient.get(url, anthropicHeaders(provider, apiKey))
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return HealthCheckResult(
                    status = status,
                    message = msg,
                    stage = ConnectionCheckStage.FAILED,
                    configValid = true,
                    apiReachable = false
                )
            }
        val parsedQuota = AdapterCommon.parseRateLimitHeaders(response.headers)
        if (response.statusCode in 200..299) {
            val validJson = runCatching { JSONObject(response.body).optJSONArray("data") != null }.getOrDefault(false)
            return HealthCheckResult(
                status = ProviderHealthStatus.CONNECTED,
                message = "Anthropic credentials accepted & /models reachable (HTTP ${response.statusCode}).",
                httpCode = response.statusCode,
                quotaHeader = parsedQuota?.summaryText,
                parsedQuota = parsedQuota,
                stage = if (validJson) ConnectionCheckStage.MODELS_DISCOVERED else ConnectionCheckStage.CREDENTIALS_ACCEPTED,
                configValid = true,
                apiReachable = true,
                credentialsAccepted = true,
                modelDiscoverySucceeded = validJson,
                inferenceSucceeded = false
            )
        }
        val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
        return HealthCheckResult(
            status = status,
            message = msg,
            httpCode = response.statusCode,
            quotaHeader = parsedQuota?.summaryText,
            parsedQuota = parsedQuota,
            stage = ConnectionCheckStage.API_REACHABLE,
            configValid = true,
            apiReachable = true,
            credentialsAccepted = false
        )
    }

    override suspend fun testFreeInference(
        provider: AiProviderEntity,
        apiKey: String,
        model: AiModelEntity
    ): HealthCheckResult = HealthCheckResult(
        status = ProviderHealthStatus.UNKNOWN_STATUS,
        message = "Anthropic models are paid by default; confirm credits or explicit spending approval before testing execution.",
        stage = ConnectionCheckStage.FAILED,
        configValid = true
    )

    override suspend fun discoverModels(
        provider: AiProviderEntity,
        apiKey: String
    ): Result<List<DiscoveredModel>> {
        val baseModelsUrl = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint.ifBlank { "/models" })
        val headers = anthropicHeaders(provider, apiKey)
        val models = mutableListOf<DiscoveredModel>()
        val visitedCursors = mutableSetOf<String>()
        var afterId: String? = null
        var pageCount = 0

        while (pageCount < AdapterCommon.MAX_DISCOVERY_PAGES) {
            pageCount++
            val url = if (afterId.isNullOrBlank()) {
                baseModelsUrl
            } else {
                AdapterCommon.appendQueryParam(baseModelsUrl, "after_id", afterId)
            }
            val response = httpClient.get(url, headers)
                .getOrElse { ex ->
                    val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                    return Result.failure(AiProviderException(status, msg))
                }
            val parsedQuota = AdapterCommon.parseRateLimitHeaders(response.headers)
            if (response.statusCode !in 200..299) {
                val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
                return Result.failure(AiProviderException(status, msg, response.statusCode, parsedQuota?.summaryText, parsedQuota))
            }

            try {
                val root = JSONObject(response.body)
                val data = root.optJSONArray("data")
                    ?: return Result.failure(AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed Anthropic /models response."))
                var lastSeenId = ""
                for (i in 0 until data.length()) {
                    val obj = data.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    if (id.isEmpty()) continue
                    lastSeenId = id
                    val displayName = obj.optString("display_name", "").trim().ifEmpty { id }
                    models += DiscoveredModel(
                        providerId = provider.id,
                        modelId = id,
                        displayName = displayName,
                        modelFamily = AdapterCommon.inferModelFamily(id),
                        contextWindow = obj.optInt("max_tokens", 0).takeIf { it > 0 } ?: 200_000,
                        isFreeTierEligible = false,
                        accountAccessStatus = "DISCOVERED",
                        supportedEndpoint = "/messages",
                        supportsJsonMode = false,
                        supportsVision = false,
                        supportsTools = false,
                        supportsStreaming = false,
                        supportsReasoning = id.contains("3-7") || id.contains("4"),
                        isFreeVerified = false,
                        metadataSource = "Anthropic /models"
                    )
                }

                val hasMore = root.optBoolean("has_more", false)
                val nextCursor = root.optString("last_id", "").trim().ifEmpty { lastSeenId }
                if (!hasMore || nextCursor.isEmpty() || !visitedCursors.add(nextCursor)) {
                    break
                }
                afterId = nextCursor
            } catch (_: JSONException) {
                return Result.failure(AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed JSON returned by Anthropic /models."))
            }
        }
        return Result.success(models.distinctBy { it.modelId }.take(AdapterCommon.MAX_DISCOVERED_MODELS))
    }

    override suspend fun sendChat(
        provider: AiProviderEntity,
        apiKey: String,
        modelId: String,
        request: AiRequest
    ): Result<AiResponse> {
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, "/messages")
        val messages = JSONArray().apply {
            request.history.takeLast(8).forEach { msg ->
                put(JSONObject().put("role", msg.role).put("content", msg.content))
            }
            put(JSONObject().put("role", "user").put("content", request.prompt))
        }
        val payload = JSONObject().apply {
            put("model", modelId)
            put("max_tokens", request.maxTokens)
            put("system", AdapterCommon.systemPromptForTask(request.taskType))
            put("messages", messages)
        }.toString()

        val startedNs = System.nanoTime()
        val response = httpClient.postJson(url, anthropicHeaders(provider, apiKey), payload)
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return Result.failure(AiProviderException(status, msg))
            }
        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        val parsedQuota = AdapterCommon.parseRateLimitHeaders(response.headers)
        if (response.statusCode !in 200..299) {
            val enrichedQuota = AdapterCommon.enrichParsedQuotaFromBody(parsedQuota, response.body)
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
            return Result.failure(AiProviderException(status, msg, response.statusCode, enrichedQuota?.summaryText, enrichedQuota))
        }

        return try {
            val root = JSONObject(response.body)
            val contentArr = root.optJSONArray("content")
            val text = buildString {
                if (contentArr != null) {
                    for (i in 0 until contentArr.length()) {
                        val block = contentArr.optJSONObject(i)
                        if (block?.optString("type") == "text") {
                            val t = block.optString("text", "")
                            if (t.isNotEmpty()) {
                                if (isNotEmpty()) append("\n")
                                append(t)
                            }
                        }
                    }
                }
            }.trim()
            if (text.isEmpty()) {
                return Result.failure(AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Anthropic returned an empty response."))
            }
            val usage = root.optJSONObject("usage")
            val inTok = usage?.optInt("input_tokens", -1)?.takeIf { it >= 0 }
            val outTok = usage?.optInt("output_tokens", -1)?.takeIf { it >= 0 }
            val totalTok = if (inTok != null && outTok != null) inTok + outTok else null
            Result.success(
                AiResponse(
                    text = text,
                    providerId = provider.id,
                    providerName = provider.displayName,
                    modelId = modelId,
                    promptTokens = inTok,
                    completionTokens = outTok,
                    totalTokens = totalTok,
                    providerQuotaHeader = parsedQuota?.summaryText,
                    parsedQuota = parsedQuota,
                    latencyMs = elapsedMs
                )
            )
        } catch (_: JSONException) {
            Result.failure(AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed JSON returned by Anthropic /messages."))
        }
    }
}

/**
 * Honest placeholder adapter for providers declared as CUSTOM_ADAPTER.
 * Never pretends unsupported protocols work automatically.
 */
class CustomProtocolFallbackAdapter : AiProviderAdapter {
    override fun supports(format: ApiFormat): Boolean = format == ApiFormat.CUSTOM_ADAPTER

    override suspend fun testConnection(
        provider: AiProviderEntity,
        apiKey: String
    ): HealthCheckResult = HealthCheckResult(
        status = ProviderHealthStatus.UNKNOWN_STATUS,
        message = "Custom non-standard protocol is not implemented. Use OpenAI-Compatible, Gemini-Compatible, or Anthropic-Compatible.",
        stage = ConnectionCheckStage.FAILED,
        configValid = false
    )

    override suspend fun testFreeInference(
        provider: AiProviderEntity,
        apiKey: String,
        model: AiModelEntity
    ): HealthCheckResult = testConnection(provider, apiKey)

    override suspend fun discoverModels(
        provider: AiProviderEntity,
        apiKey: String
    ): Result<List<DiscoveredModel>> = Result.failure(
        AiProviderException(
            ProviderHealthStatus.UNKNOWN_STATUS,
            "Automatic model discovery is unavailable for CUSTOM_ADAPTER providers."
        )
    )

    override suspend fun sendChat(
        provider: AiProviderEntity,
        apiKey: String,
        modelId: String,
        request: AiRequest
    ): Result<AiResponse> = Result.failure(
        AiProviderException(
            ProviderHealthStatus.UNKNOWN_STATUS,
            "CUSTOM_ADAPTER protocol is not implemented and cannot execute requests."
        )
    )
}

class AiProviderException(
    val healthStatus: ProviderHealthStatus,
    override val message: String,
    val httpCode: Int? = null,
    val quotaHeader: String? = null,
    val parsedQuota: ParsedRateLimitHeaders? = null
) : Exception(message)

class ProviderAdapterRegistry(
    private val adapters: List<AiProviderAdapter>
) {
    fun adapterFor(format: ApiFormat): AiProviderAdapter =
        adapters.firstOrNull { it.supports(format) } ?: CustomProtocolFallbackAdapter()

    companion object {
        fun default(httpClient: AiHttpClient = HttpUrlConnectionAiHttpClient()): ProviderAdapterRegistry =
            ProviderAdapterRegistry(
                listOf(
                    OpenAiCompatibleAdapter(httpClient),
                    GeminiCompatibleAdapter(httpClient),
                    AnthropicCompatibleAdapter(httpClient),
                    CustomProtocolFallbackAdapter()
                )
            )
    }
}
