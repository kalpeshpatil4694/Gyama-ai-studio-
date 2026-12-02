package com.gyama.app.core.ai

import com.gyama.app.data.local.entity.AiProviderEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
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
 * Pure JDK HTTPS client with strict HTTPS enforcement, conservative timeouts,
 * and zero third-party networking dependencies. Never logs raw secrets or headers.
 */
class HttpUrlConnectionAiHttpClient(
    private val connectTimeoutMs: Int = 15_000,
    private val readTimeoutMs: Int = 45_000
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
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val responseText = stream?.let { input ->
                    BufferedReader(InputStreamReader(input, StandardCharsets.UTF_8)).use { it.readText() }
                } ?: ""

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
}

interface AiProviderAdapter {
    fun supports(format: ApiFormat): Boolean

    suspend fun testConnection(
        provider: AiProviderEntity,
        apiKey: String,
        testModelId: String?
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

    fun extractQuotaSummary(headers: Map<String, String>): String? {
        val reqRem = headers["x-ratelimit-remaining-requests"]
        val reqLim = headers["x-ratelimit-limit-requests"]
        val tokRem = headers["x-ratelimit-remaining-tokens"]
        val tokLim = headers["x-ratelimit-limit-tokens"]
        val retryAfter = headers["retry-after"]
        val parts = mutableListOf<String>()
        if (!reqRem.isNullOrBlank()) {
            parts += if (!reqLim.isNullOrBlank()) "Requests: $reqRem/$reqLim" else "Requests remaining: $reqRem"
        }
        if (!tokRem.isNullOrBlank()) {
            parts += if (!tokLim.isNullOrBlank()) "Tokens: $tokRem/$tokLim" else "Tokens remaining: $tokRem"
        }
        if (!retryAfter.isNullOrBlank()) {
            parts += "Retry-After: ${retryAfter}s"
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    fun classifyHttpError(code: Int, body: String): Pair<ProviderHealthStatus, String> {
        val errorMessage = extractJsonErrorMessage(body)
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
        apiKey: String,
        testModelId: String?
    ): HealthCheckResult {
        if (provider.supportsModelDiscovery && provider.modelsEndpoint.isNotBlank()) {
            val url = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint)
            val response = httpClient.get(url, AdapterCommon.buildHeaders(provider, apiKey))
                .getOrElse { ex ->
                    return HealthCheckResult(
                        status = ProviderHealthStatus.NETWORK_ERROR,
                        message = ex.message ?: "Network error while connecting to ${provider.displayName}"
                    )
                }
            val quota = AdapterCommon.extractQuotaSummary(response.headers)
            if (response.statusCode in 200..299) {
                return HealthCheckResult(
                    status = ProviderHealthStatus.CONNECTED,
                    message = "Connected to ${provider.displayName} (HTTP ${response.statusCode}).",
                    httpCode = response.statusCode,
                    quotaHeader = quota
                )
            }
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body)
            return HealthCheckResult(status = status, message = msg, httpCode = response.statusCode, quotaHeader = quota)
        }

        // Fallback minimal chat ping when /models discovery is unsupported
        val model = testModelId?.takeIf { it.isNotBlank() }
            ?: return HealthCheckResult(
                status = ProviderHealthStatus.MODEL_UNAVAILABLE,
                message = "Add at least one Model ID to test this provider."
            )
        val pingResult = sendChat(
            provider = provider,
            apiKey = apiKey,
            modelId = model,
            request = AiRequest(prompt = "Reply with OK.", maxTokens = 8)
        )
        return pingResult.fold(
            onSuccess = { resp ->
                HealthCheckResult(
                    status = ProviderHealthStatus.CONNECTED,
                    message = "Connected using model $model.",
                    httpCode = 200,
                    quotaHeader = resp.providerQuotaHeader
                )
            },
            onFailure = { ex ->
                val aiEx = ex as? AiProviderException
                HealthCheckResult(
                    status = aiEx?.healthStatus ?: ProviderHealthStatus.NETWORK_ERROR,
                    message = ex.message ?: "Connection test failed.",
                    httpCode = aiEx?.httpCode,
                    quotaHeader = aiEx?.quotaHeader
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
                return Result.failure(
                    AiProviderException(ProviderHealthStatus.NETWORK_ERROR, ex.message ?: "Network error")
                )
            }

        if (response.statusCode !in 200..299) {
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body)
            return Result.failure(
                AiProviderException(
                    healthStatus = status,
                    message = msg,
                    httpCode = response.statusCode,
                    quotaHeader = AdapterCommon.extractQuotaSummary(response.headers)
                )
            )
        }

        return runCatching {
            val root = JSONObject(response.body)
            val data = root.optJSONArray("data") ?: JSONArray()
            val models = mutableListOf<DiscoveredModel>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim()
                if (id.isEmpty()) continue
                // On OpenRouter free preset, prioritize/tag ':free' models honestly
                if (provider.id == "openrouter_free" && !id.endsWith(":free")) continue
                val name = obj.optString("name", "").trim().ifEmpty { id }
                val ctx = obj.optInt("context_window", obj.optInt("context_length", 0)).takeIf { it > 0 }
                val isFree = provider.freeTierStatus == FreeTierStatus.FREE_VERIFIED || id.endsWith(":free")
                models += DiscoveredModel(
                    modelId = id,
                    displayName = name,
                    contextWindow = ctx,
                    supportsJsonMode = true,
                    supportsVision = id.contains("vision", true) || id.contains("gemini", true) || id.contains("4o", true),
                    supportsTools = true,
                    supportsStreaming = true,
                    isFreeVerified = isFree
                )
            }
            models.distinctBy { it.modelId }.take(60)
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
                return Result.failure(
                    AiProviderException(ProviderHealthStatus.NETWORK_ERROR, ex.message ?: "Network error")
                )
            }

        val quotaHeader = AdapterCommon.extractQuotaSummary(response.headers)
        if (response.statusCode !in 200..299) {
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body)
            return Result.failure(
                AiProviderException(status, msg, response.statusCode, quotaHeader)
            )
        }

        return runCatching {
            val root = JSONObject(response.body)
            val choices = root.optJSONArray("choices")
            val firstChoice = choices?.optJSONObject(0)
            val messageObj = firstChoice?.optJSONObject("message")
            val text = messageObj?.optString("content", "")?.trim().orEmpty()
            if (text.isEmpty()) {
                throw AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Provider returned an empty response.")
            }
            val usage = root.optJSONObject("usage")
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
        apiKey: String,
        testModelId: String?
    ): HealthCheckResult {
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint.ifBlank { "/models" })
        val response = httpClient.get(url, AdapterCommon.buildHeaders(provider, apiKey))
            .getOrElse { ex ->
                return HealthCheckResult(
                    status = ProviderHealthStatus.NETWORK_ERROR,
                    message = ex.message ?: "Network error connecting to Gemini."
                )
            }
        val quota = AdapterCommon.extractQuotaSummary(response.headers)
        if (response.statusCode in 200..299) {
            return HealthCheckResult(
                status = ProviderHealthStatus.CONNECTED,
                message = "Connected to ${provider.displayName} (HTTP ${response.statusCode}).",
                httpCode = response.statusCode,
                quotaHeader = quota
            )
        }
        val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body)
        return HealthCheckResult(status = status, message = msg, httpCode = response.statusCode, quotaHeader = quota)
    }

    override suspend fun discoverModels(
        provider: AiProviderEntity,
        apiKey: String
    ): Result<List<DiscoveredModel>> {
        val url = AdapterCommon.resolveEndpoint(provider.baseUrl, provider.modelsEndpoint.ifBlank { "/models" })
        val response = httpClient.get(url, AdapterCommon.buildHeaders(provider, apiKey))
            .getOrElse { ex ->
                return Result.failure(
                    AiProviderException(ProviderHealthStatus.NETWORK_ERROR, ex.message ?: "Network error")
                )
            }
        if (response.statusCode !in 200..299) {
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body)
            return Result.failure(
                AiProviderException(status, msg, response.statusCode, AdapterCommon.extractQuotaSummary(response.headers))
            )
        }

        return runCatching {
            val root = JSONObject(response.body)
            val arr = root.optJSONArray("models") ?: JSONArray()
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
                discovered += DiscoveredModel(
                    modelId = cleanId,
                    displayName = displayName,
                    contextWindow = inputLimit,
                    supportsJsonMode = true,
                    supportsVision = cleanId.contains("gemini", true),
                    supportsTools = true,
                    supportsStreaming = true,
                    isFreeVerified = provider.freeTierStatus == FreeTierStatus.FREE_VERIFIED
                )
            }
            discovered.distinctBy { it.modelId }.take(50)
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
                return Result.failure(
                    AiProviderException(ProviderHealthStatus.NETWORK_ERROR, ex.message ?: "Network error")
                )
            }

        val quotaHeader = AdapterCommon.extractQuotaSummary(response.headers)
        if (response.statusCode !in 200..299) {
            val (status, msg) = AdapterCommon.classifyHttpError(response.statusCode, response.body)
            return Result.failure(
                AiProviderException(status, msg, response.statusCode, quotaHeader)
            )
        }

        return runCatching {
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
                throw AiProviderException(ProviderHealthStatus.UNKNOWN_STATUS, "Gemini returned an empty response.")
            }
            val usage = root.optJSONObject("usageMetadata")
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
        apiKey: String,
        testModelId: String?
    ): HealthCheckResult = HealthCheckResult(
        status = ProviderHealthStatus.UNKNOWN_STATUS,
        message = "Custom non-standard protocol requires a dedicated adapter module. Switch to OpenAI-Compatible or Gemini-Compatible if supported by the provider."
    )

    override suspend fun discoverModels(
        provider: AiProviderEntity,
        apiKey: String
    ): Result<List<DiscoveredModel>> = Result.failure(
        AiProviderException(
            ProviderHealthStatus.UNKNOWN_STATUS,
            "Automatic model discovery is unavailable for CUSTOM_ADAPTER providers. Enter Model IDs manually."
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
            "CUSTOM_ADAPTER protocol cannot execute requests until an adapter is implemented for ${provider.displayName}."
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
