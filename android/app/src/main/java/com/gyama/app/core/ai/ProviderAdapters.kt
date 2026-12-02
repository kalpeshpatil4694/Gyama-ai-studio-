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
                if (code in 300..399) {
                    throw SecurityException("err_provider_redirect_blocked")
                }

                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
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
        const val MAX_RESPONSE_BYTES = 1_048_576 // 1 MiB ceiling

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
    fun buildHeaders(provider: AiProviderEntity, apiKey: String): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        val extra = parseNonSecretHeaders(provider.nonSecretHeadersJson)
        ProviderSecurityValidator.stripSecretHeaders(extra).forEach { (k, v) ->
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

    /**
     * Extracts ONLY genuine provider-supplied rate limit / quota / reset headers.
     * Never invents quota numbers or reset dates.
     */
    fun extractQuotaSummary(headers: Map<String, String>): String? {
        val reqRem = headers["x-ratelimit-remaining-requests"]
        val reqLim = headers["x-ratelimit-limit-requests"]
        val reqReset = headers["x-ratelimit-reset-requests"]
        val tokRem = headers["x-ratelimit-remaining-tokens"]
        val tokLim = headers["x-ratelimit-limit-tokens"]
        val tokReset = headers["x-ratelimit-reset-tokens"]
        val retryAfter = headers["retry-after"]
        val parts = mutableListOf<String>()
        if (!reqRem.isNullOrBlank()) {
            parts += if (!reqLim.isNullOrBlank()) "Requests: $reqRem/$reqLim" else "Requests remaining: $reqRem"
        }
        if (!reqReset.isNullOrBlank()) {
            parts += "Req reset: $reqReset"
        }
        if (!tokRem.isNullOrBlank()) {
            parts += if (!tokLim.isNullOrBlank()) "Tokens: $tokRem/$tokLim" else "Tokens remaining: $tokRem"
        }
        if (!tokReset.isNullOrBlank()) {
            parts += "Tok reset: $tokReset"
        }
        if (!retryAfter.isNullOrBlank()) {
            parts += "Retry-After: ${retryAfter}s"
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    fun classifyHttpError(code: Int, body: String, rawSecret: String? = null): Pair<ProviderHealthStatus, String> {
        val errorMessage = ApiKeyManager.redactSecrets(extractJsonErrorMessage(body), rawSecret)
        val lower = (errorMessage + " " + body).lowercase()
        return when (code) {
            401, 403 -> ProviderHealthStatus.INVALID_KEY to
                (errorMessage.ifBlank { "Authentication failed (HTTP $code). Verify your API key." })
            404 -> ProviderHealthStatus.MODEL_UNAVAILABLE to
                (errorMessage.ifBlank { "Endpoint or model not found (HTTP 404)." })
            429 -> {
                val isQuota = lower.contains("quota") || lower.contains("exhausted") || lower.contains("insufficient")
                val status = if (isQuota) ProviderHealthStatus.QUOTA_EXHAUSTED else ProviderHealthStatus.RATE_LIMITED
                status to (errorMessage.ifBlank { "Rate limit or free quota reached (HTTP 429)." })
            }
            in 500..599 -> ProviderHealthStatus.UNKNOWN_STATUS to
                (errorMessage.ifBlank { "Provider server error (HTTP $code)." })
            else -> ProviderHealthStatus.UNKNOWN_STATUS to
                (errorMessage.ifBlank { "Unexpected HTTP $code response." })
        }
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
 * GitHub Models, and compatible custom HTTPS providers).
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

        // Only issue non-billable GET /models check here; never auto-issue inference on unknown-cost providers
        if (!provider.supportsModelDiscovery || provider.modelsEndpoint.isBlank()) {
            return HealthCheckResult(
                status = ProviderHealthStatus.NOT_CONNECTED,
                message = "Configuration is valid. This provider does not expose a non-billable /models endpoint; inference test was NOT run automatically to enforce Zero-Cost Policy.",
                stage = ConnectionCheckStage.CONFIG_VALID,
                configValid = true,
                apiReachable = false,
                credentialsAccepted = false,
                modelDiscoverySucceeded = false,
                inferenceSucceeded = false
            )
        }

        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint)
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

        val quota = AdapterCommon.extractQuotaSummary(response.headers)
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
            quotaHeader = quota,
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
        val costEval = FreeCostPolicyValidator.evaluate(provider, model)
        if (!costEval.eligibleForAutoRouting) {
            return HealthCheckResult(
                status = ProviderHealthStatus.UNKNOWN_STATUS,
                message = costEval.reason,
                stage = ConnectionCheckStage.FAILED,
                configValid = true
            )
        }

        val result = sendChat(
            provider = provider,
            apiKey = apiKey,
            modelId = model.modelId,
            request = AiRequest(prompt = "Reply with OK.", maxTokens = 8)
        )
        return result.fold(
            onSuccess = { resp ->
                HealthCheckResult(
                    status = ProviderHealthStatus.CONNECTED,
                    message = "Free inference verified with ${model.modelId}.",
                    httpCode = 200,
                    quotaHeader = resp.providerQuotaHeader,
                    stage = ConnectionCheckStage.INFERENCE_VERIFIED,
                    configValid = true,
                    apiReachable = true,
                    credentialsAccepted = true,
                    modelDiscoverySucceeded = provider.supportsModelDiscovery,
                    inferenceSucceeded = true
                )
            },
            onFailure = { ex ->
                val aiEx = ex as? AiProviderException
                HealthCheckResult(
                    status = aiEx?.healthStatus ?: ProviderHealthStatus.NETWORK_ERROR,
                    message = ApiKeyManager.redactSecrets(ex.message ?: "Inference test failed.", apiKey),
                    httpCode = aiEx?.httpCode,
                    quotaHeader = aiEx?.quotaHeader,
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
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint)
        val response = httpClient.get(url, AdapterCommon.buildHeaders(provider, apiKey))
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return Result.failure(AiProviderException(status, msg))
            }

        if (response.statusCode !in 200..299) {
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
            return Result.failure(
                AiProviderException(
                    healthStatus = status,
                    message = msg,
                    httpCode = response.statusCode,
                    quotaHeader = AdapterCommon.extractQuotaSummary(response.headers)
                )
            )
        }

        return try {
            val root = JSONObject(response.body)
            val data = root.optJSONArray("data")
                ?: return Result.failure(
                    AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed model list response: missing 'data' array.")
                )
            val models = mutableListOf<DiscoveredModel>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isEmpty()) continue
                if (FreeCostPolicyValidator.isOpenRouterProvider(provider.id, provider.baseUrl) &&
                    !id.lowercase().endsWith(":free")
                ) {
                    continue
                }
                val name = obj.optString("name", "").trim().ifEmpty { id }
                val ctx = obj.optInt("context_window", obj.optInt("context_length", 0)).takeIf { it > 0 }
                val isFreeVerified = FreeCostPolicyValidator.isKnownVerifiedFreeModel(
                    providerId = provider.id,
                    baseUrl = provider.baseUrl,
                    modelId = id,
                    isBuiltIn = provider.isBuiltIn
                )
                // Capability accuracy: Vision, Tools, and Streaming are NOT implemented in GYAMA yet
                models += DiscoveredModel(
                    modelId = id,
                    displayName = name,
                    contextWindow = ctx,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = isFreeVerified
                )
            }
            Result.success(models.distinctBy { it.modelId }.take(60))
        } catch (_: JSONException) {
            Result.failure(
                AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed JSON returned by provider /models endpoint.")
            )
        }
    }

    override suspend fun sendChat(
        provider: AiProviderEntity,
        apiKey: String,
        modelId: String,
        request: AiRequest
    ): Result<AiResponse> {
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, "/chat/completions")
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", AdapterCommon.systemPromptForTask(request.taskType)))
            request.history.takeLast(8).forEach { msg ->
                put(JSONObject().put("role", msg.role).put("content", msg.content))
            }
            put(JSONObject().put("role", "user").put("content", request.prompt))
        }
        val payload = JSONObject().apply {
            put("model", modelId)
            put("messages", messages)
            put("max_tokens", request.maxTokens)
            if (request.requireJsonMode) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
        }.toString()

        val response = httpClient.postJson(url, AdapterCommon.buildHeaders(provider, apiKey), payload)
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return Result.failure(AiProviderException(status, msg))
            }

        val quotaHeader = AdapterCommon.extractQuotaSummary(response.headers)
        if (response.statusCode !in 200..299) {
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
            return Result.failure(
                AiProviderException(status, msg, response.statusCode, quotaHeader)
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
                    providerQuotaHeader = quotaHeader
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
        val quota = AdapterCommon.extractQuotaSummary(response.headers)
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
            quotaHeader = quota,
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
        val costEval = FreeCostPolicyValidator.evaluate(provider, model)
        if (!costEval.eligibleForAutoRouting) {
            return HealthCheckResult(
                status = ProviderHealthStatus.UNKNOWN_STATUS,
                message = costEval.reason,
                stage = ConnectionCheckStage.FAILED,
                configValid = true
            )
        }
        val result = sendChat(
            provider = provider,
            apiKey = apiKey,
            modelId = model.modelId,
            request = AiRequest(prompt = "Reply with OK.", maxTokens = 8)
        )
        return result.fold(
            onSuccess = { resp ->
                HealthCheckResult(
                    status = ProviderHealthStatus.CONNECTED,
                    message = "Free inference verified with ${model.modelId}.",
                    httpCode = 200,
                    quotaHeader = resp.providerQuotaHeader,
                    stage = ConnectionCheckStage.INFERENCE_VERIFIED,
                    configValid = true,
                    apiReachable = true,
                    credentialsAccepted = true,
                    modelDiscoverySucceeded = true,
                    inferenceSucceeded = true
                )
            },
            onFailure = { ex ->
                val aiEx = ex as? AiProviderException
                HealthCheckResult(
                    status = aiEx?.healthStatus ?: ProviderHealthStatus.NETWORK_ERROR,
                    message = ApiKeyManager.redactSecrets(ex.message ?: "Inference test failed.", apiKey),
                    httpCode = aiEx?.httpCode,
                    quotaHeader = aiEx?.quotaHeader,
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
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint.ifBlank { "/models" })
        val response = httpClient.get(url, AdapterCommon.buildHeaders(provider, apiKey))
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return Result.failure(AiProviderException(status, msg))
            }
        if (response.statusCode !in 200..299) {
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
            return Result.failure(
                AiProviderException(status, msg, response.statusCode, AdapterCommon.extractQuotaSummary(response.headers))
            )
        }

        return try {
            val root = JSONObject(response.body)
            val arr = root.optJSONArray("models")
                ?: return Result.failure(
                    AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed Gemini /models response: missing 'models' array.")
                )
            val discovered = mutableListOf<DiscoveredModel>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val methods = obj.optJSONArray("supportedGenerationMethods")
                var canGenerate = false
                if (methods != null) {
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j) == "generateContent") {
                            canGenerate = true
                            break
                        }
                    }
                }
                if (!canGenerate) continue
                val rawName = obj.optString("name", "").trim()
                val cleanId = rawName.removePrefix("models/")
                if (cleanId.isEmpty()) continue
                val displayName = obj.optString("displayName", "").trim().ifEmpty { cleanId }
                val inputLimit = obj.optInt("inputTokenLimit", 0).takeIf { it > 0 }
                val isFreeVerified = FreeCostPolicyValidator.isKnownVerifiedFreeModel(
                    providerId = provider.id,
                    baseUrl = provider.baseUrl,
                    modelId = cleanId,
                    isBuiltIn = provider.isBuiltIn
                )
                // Capability accuracy: Vision, Tools, and Streaming are NOT implemented in GYAMA yet
                discovered += DiscoveredModel(
                    modelId = cleanId,
                    displayName = displayName,
                    contextWindow = inputLimit,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = isFreeVerified
                )
            }
            Result.success(discovered.distinctBy { it.modelId }.take(50))
        } catch (_: JSONException) {
            Result.failure(
                AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Malformed JSON returned by Gemini /models endpoint.")
            )
        }
    }

    override suspend fun sendChat(
        provider: AiProviderEntity,
        apiKey: String,
        modelId: String,
        request: AiRequest
    ): Result<AiResponse> {
        val cleanModel = modelId.removePrefix("models/").trim()
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, "/models/$cleanModel:generateContent")

        val contents = JSONArray().apply {
            request.history.takeLast(8).forEach { msg ->
                val geminiRole = if (msg.role.equals("assistant", ignoreCase = true)) "model" else "user"
                put(
                    JSONObject()
                        .put("role", geminiRole)
                        .put("parts", JSONArray().put(JSONObject().put("text", msg.content)))
                )
            }
            put(
                JSONObject()
                    .put("role", "user")
                    .put("parts", JSONArray().put(JSONObject().put("text", request.prompt)))
            )
        }

        val generationConfig = JSONObject().apply {
            put("maxOutputTokens", request.maxTokens)
            if (request.requireJsonMode) {
                put("responseMimeType", "application/json")
            }
        }

        val payload = JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put("parts", JSONArray().put(JSONObject().put("text", AdapterCommon.systemPromptForTask(request.taskType))))
            )
            put("contents", contents)
            put("generationConfig", generationConfig)
        }.toString()

        val response = httpClient.postJson(url, AdapterCommon.buildHeaders(provider, apiKey), payload)
            .getOrElse { ex ->
                val (status, msg) = AdapterCommon.classifyNetworkException(ex, apiKey)
                return Result.failure(AiProviderException(status, msg))
            }

        val quotaHeader = AdapterCommon.extractQuotaSummary(response.headers)
        if (response.statusCode !in 200..299) {
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body, apiKey)
            return Result.failure(
                AiProviderException(status, msg, response.statusCode, quotaHeader)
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
                    providerQuotaHeader = quotaHeader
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
        message = "Custom non-standard protocol is not implemented. Use OpenAI-Compatible or Gemini-Compatible.",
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
    val quotaHeader: String? = null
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
                    CustomProtocolFallbackAdapter()
                )
            )
    }
}
