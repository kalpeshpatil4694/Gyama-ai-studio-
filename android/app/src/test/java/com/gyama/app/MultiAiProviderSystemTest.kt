package com.gyama.app

import com.gyama.app.core.ai.AdapterCommon
import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.AiHttpResponse
import com.gyama.app.core.ai.AiProviderException
import com.gyama.app.core.ai.AiRequest
import com.gyama.app.core.ai.AiRoutingEngine
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.ApiFormat
import com.gyama.app.core.ai.AuthType
import com.gyama.app.core.ai.BuiltInProviderCatalog
import com.gyama.app.core.ai.ConnectionCheckStage
import com.gyama.app.core.ai.CostClassification
import com.gyama.app.core.ai.DnsResolver
import com.gyama.app.core.ai.FreeCostPolicyValidator
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.GeminiCompatibleAdapter
import com.gyama.app.core.ai.OpenAiCompatibleAdapter
import com.gyama.app.core.ai.ProviderAdapterRegistry
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.ai.ProviderSecurityValidator
import com.gyama.app.core.ai.HttpUrlConnectionAiHttpClient
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.SecretKeyStore
import com.gyama.app.core.security.SecurePrefs
import com.gyama.app.core.security.SecureStorageUnavailableException
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.InetAddress
import java.net.SocketTimeoutException

class MultiAiProviderSystemTest {

    private class InMemorySecretStore(private val available: Boolean = true) : SecretKeyStore {
        private val map = mutableMapOf<String, String>()
        override fun isAvailable(): Boolean = available
        override fun putSecret(keyId: String, secret: String) {
            if (!available) throw SecureStorageUnavailableException("Unavailable")
            map[keyId] = secret
        }
        override fun getSecret(keyId: String): String? = if (available) map[keyId] else null
        override fun removeSecret(keyId: String) { map.remove(keyId) }
    }

    private class FakeHttpClient(
        private val onGet: (String, Map<String, String>) -> Result<AiHttpResponse> = { _, _ ->
            Result.failure(UnsupportedOperationException("GET not stubbed"))
        },
        private val onPost: (String, Map<String, String>, String) -> Result<AiHttpResponse> = { _, _, _ ->
            Result.failure(UnsupportedOperationException("POST not stubbed"))
        }
    ) : AiHttpClient {
        override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
            onGet(url, headers)

        override suspend fun postJson(
            url: String,
            headers: Map<String, String>,
            jsonBody: String
        ): Result<AiHttpResponse> = onPost(url, headers, jsonBody)
    }

    // 1 & 2. SecurePrefs fail-closed & no plaintext fallback
    @Test
    fun securePrefsFailsClosedWithNoPlaintextFallback() {
        var legacyCleaned = false
        val brokenPrefs = SecurePrefs(
            prefsFactory = { throw SecurityException("Keystore unavailable") },
            legacyCleanup = { legacyCleaned = true }
        )

        assertTrue(legacyCleaned)
        assertFalse(brokenPrefs.isEncryptionAvailable)
        assertNotNull(brokenPrefs.initializationError)
        try {
            brokenPrefs.getString("any_key")
            fail("Expected SecureStorageUnavailableException when encryption is unavailable")
        } catch (_: SecureStorageUnavailableException) {
            // Reads must fail closed; never return a plaintext/default value.
        }

        try {
            brokenPrefs.putString("api_key_1", "gsk_secret_should_never_store")
            fail("Expected SecureStorageUnavailableException when encryption is unavailable")
        } catch (_: SecureStorageUnavailableException) {
            // Expected fail-closed behavior
        }

        val manager = ApiKeyManager(InMemorySecretStore(available = false))
        assertFalse(manager.isSecureStorageAvailable())
        val saveResult = manager.saveKey("k1", "gsk_secret_12345678")
        assertTrue(saveResult.isFailure)
        assertEquals("err_secure_storage_unavailable", saveResult.exceptionOrNull()?.message)
    }

    // 15. SSRF / private IP / userInfo / non-443 port / DNS rebinding protection
    @Test
    fun securityValidatorRejectsHttpLocalObfuscatedPortsUserInfoAndDnsRebinding() = runTest {
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("http://api.groq.com/openai/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://localhost:8080/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://127.0.0.1/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://192.168.1.5/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://10.0.0.2/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://172.16.0.1/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://169.254.169.254/latest").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://100.64.0.1/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://2130706433/v1").isValid) // decimal loopback
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://0x7f000001/v1").isValid) // hex loopback
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://user:pass@api.groq.com/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://api.groq.com:8443/v1").isValid)
        assertTrue(ProviderSecurityValidator.validateHttpsUrl("https://api.groq.com/openai/v1").isValid)
        assertTrue(ProviderSecurityValidator.validateHttpsUrl("https://api.groq.com:443/openai/v1").isValid)

        // Unsupported custom adapter protocol rejected
        assertFalse(ProviderSecurityValidator.isProtocolSupportedForExecution(ApiFormat.CUSTOM_ADAPTER))
        assertTrue(ProviderSecurityValidator.isProtocolSupportedForExecution(ApiFormat.OPENAI_COMPATIBLE))
        assertTrue(ProviderSecurityValidator.isProtocolSupportedForExecution(ApiFormat.GEMINI_COMPATIBLE))

        // DNS rebinding / private IP resolution blocked before socket connection
        val evilDns = object : DnsResolver {
            override fun resolveAll(host: String): List<InetAddress> =
                listOf(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))
        }
        val dnsValidation = ProviderSecurityValidator.validateResolvedHost("evil.example.com", evilDns)
        assertFalse(dnsValidation.isValid)
        assertEquals("err_provider_host_blocked", dnsValidation.errorKey)

        val httpClient = HttpUrlConnectionAiHttpClient(dnsResolver = evilDns)
        val blockedReq = httpClient.get("https://evil.example.com/v1/models", emptyMap())
        assertTrue(blockedReq.isFailure)
    }

    @Test
    fun securityValidatorBlocksHeaderInjectionAndStripsSecrets() {
        assertFalse(
            ProviderSecurityValidator.validateCustomHeaders(mapOf("X-Test" to "abc\r\nInjected: 1")).isValid
        )
        assertFalse(ProviderSecurityValidator.validateAuthHeaderName("Authorization\r\nEvil").isValid)
        val stripped = ProviderSecurityValidator.stripSecretHeaders(
            mapOf(
                "Authorization" to "Bearer leak",
                "x-goog-api-key" to "leak",
                "X-Title" to "GYAMA"
            )
        )
        assertEquals(mapOf("X-Title" to "GYAMA"), stripped)
    }

    @Test
    fun apiKeyManagerEncryptsMasksRedactsAndDeletesCleanly() {
        val store = InMemorySecretStore()
        val manager = ApiKeyManager(store)

        assertTrue(manager.saveKey("k1", "short").isFailure)
        assertTrue(manager.saveKey("k1", "valid_key\nwith_newline").isFailure)

        val rawSecret = "gsk_test_1234567890abcd"
        val saved = manager.saveKey("k1", rawSecret)
        assertTrue(saved.isSuccess)
        assertEquals("••••abcd", saved.getOrNull())
        assertTrue(manager.hasKey("k1"))

        val redacted = ApiKeyManager.redactSecrets("Auth error with $rawSecret and Bearer secret_token_9999", rawSecret)
        assertFalse(redacted.contains(rawSecret))
        assertFalse(redacted.contains("secret_token_9999"))

        manager.deleteKey("k1")
        assertFalse(manager.hasKey("k1"))
        assertNull(store.getSecret("k1"))
    }

    // 16. Capability accuracy — no unimplemented Vision, Tools, or Streaming flags in catalog
    @Test
    fun builtInCatalogContainsVerifiedProvidersWithAccurateCapabilitiesAndGuides() {
        assertTrue(BuiltInProviderCatalog.builtInProviders.size >= 5)
        for (spec in BuiltInProviderCatalog.builtInProviders) {
            assertTrue(ProviderSecurityValidator.validateHttpsUrl(spec.provider.baseUrl).isValid)
            assertTrue(spec.provider.apiKeyPageUrl.startsWith("https://"))
            assertTrue(spec.starterModels.isNotEmpty())
            assertTrue(spec.setupGuide.stepsEn.isNotEmpty())
            assertTrue(spec.setupGuide.stepsMr.isNotEmpty())
            spec.starterModels.forEach { model ->
                assertFalse("Vision not implemented: ${model.modelId}", model.supportsVision)
                assertFalse("Tools not implemented: ${model.modelId}", model.supportsTools)
                assertFalse("Streaming not implemented: ${model.modelId}", model.supportsStreaming)
            }
        }
    }

    // 6. OpenAI adapter discovery & chat + 12. Rate limit & reset header + 13. Bounded stream & timeout + 14. Malformed JSON
    @Test
    fun openAiAdapterHandlesSuccessRateLimitTimeoutMalformedJsonAndOversizedBody() = runTest {
        val fakeClient = FakeHttpClient(
            onGet = { url, headers ->
                assertTrue(url.endsWith("/models"))
                assertEquals("Bearer gsk_fake_key_1234", headers["Authorization"])
                Result.success(
                    AiHttpResponse(
                        statusCode = 200,
                        body = """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}""",
                        headers = mapOf(
                            "x-ratelimit-remaining-requests" to "999",
                            "x-ratelimit-reset-requests" to "5s"
                        )
                    )
                )
            },
            onPost = { url, _, _ ->
                assertTrue(url.endsWith("/chat/completions"))
                Result.success(
                    AiHttpResponse(
                        statusCode = 200,
                        body = """{"choices":[{"message":{"content":"Namaskar Kalpesh"}}],"usage":{"prompt_tokens":12,"completion_tokens":5,"total_tokens":17}}""",
                        headers = mapOf("x-ratelimit-remaining-requests" to "998")
                    )
                )
            }
        )

        val groq = BuiltInProviderCatalog.builtInProviders.first { it.provider.id == "groq" }.provider
        val adapter = OpenAiCompatibleAdapter(fakeClient)

        val health = adapter.testConnection(groq, "gsk_fake_key_1234")
        assertEquals(ProviderHealthStatus.CONNECTED, health.status)
        assertTrue(health.credentialsAccepted)
        assertEquals(ConnectionCheckStage.MODELS_DISCOVERED, health.stage)
        assertNotNull(health.quotaHeader)
        assertTrue(health.quotaHeader.orEmpty().contains("Req reset: 5s"))

        val models = adapter.discoverModels(groq, "gsk_fake_key_1234").getOrThrow()
        assertEquals(1, models.size)
        assertEquals("llama-3.3-70b-versatile", models.first().modelId)
        assertTrue(models.first().isFreeVerified)

        val reply = adapter.sendChat(groq, "gsk_fake_key_1234", "llama-3.3-70b-versatile", AiRequest("Hi")).getOrThrow()
        assertEquals("Namaskar Kalpesh", reply.text)
        assertEquals(17, reply.totalTokens)

        // Malformed JSON response handled safely
        val malformedClient = FakeHttpClient(
            onPost = { _, _, _ -> Result.success(AiHttpResponse(200, "{broken-json")) }
        )
        val malformedRes = OpenAiCompatibleAdapter(malformedClient)
            .sendChat(groq, "gsk_fake_key_1234", "llama-3.3-70b-versatile", AiRequest("Hi"))
        assertTrue(malformedRes.isFailure)
        assertTrue(malformedRes.exceptionOrNull() is AiProviderException)

        // Timeout handling
        val timeoutClient = FakeHttpClient(
            onPost = { _, _, _ -> Result.failure(SocketTimeoutException("Read timed out")) }
        )
        val timeoutRes = OpenAiCompatibleAdapter(timeoutClient)
            .sendChat(groq, "gsk_fake_key_1234", "llama-3.3-70b-versatile", AiRequest("Hi"))
        assertTrue(timeoutRes.isFailure)
        val timeoutEx = timeoutRes.exceptionOrNull() as AiProviderException
        assertEquals(ProviderHealthStatus.NETWORK_ERROR, timeoutEx.healthStatus)

        // Oversized response body bounded cleanly
        val hugePayload = ByteArray(HttpUrlConnectionAiHttpClient.MAX_RESPONSE_BYTES + 10_000) { 'A'.code.toByte() }
        try {
            HttpUrlConnectionAiHttpClient.readBoundedUtf8(
                ByteArrayInputStream(hugePayload),
                maxBytes = 1024
            )
            fail("Expected oversized response to be rejected")
        } catch (expected: IllegalStateException) {
            assertTrue(expected.message.orEmpty().contains("exceeded maximum allowed size"))
        }
    }

    @Test
    fun geminiAdapterUsesHeaderAuthAndParsesModelsAndChat() = runTest {
        val fakeClient = FakeHttpClient(
            onGet = { url, headers ->
                assertFalse(url.contains("key="))
                assertEquals("AIza_fake_key_9999", headers["x-goog-api-key"])
                Result.success(
                    AiHttpResponse(
                        statusCode = 200,
                        body = """{"models":[{"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash","inputTokenLimit":1048576,"supportedGenerationMethods":["generateContent"]}]}"""
                    )
                )
            },
            onPost = { url, headers, _ ->
                assertTrue(url.endsWith("/models/gemini-2.5-flash:generateContent"))
                assertEquals("AIza_fake_key_9999", headers["x-goog-api-key"])
                Result.success(
                    AiHttpResponse(
                        statusCode = 200,
                        body = """{"candidates":[{"content":{"parts":[{"text":"Gemini ready!"}]}}],"usageMetadata":{"promptTokenCount":10,"candidatesTokenCount":4,"totalTokenCount":14}}"""
                    )
                )
            }
        )

        val gemini = BuiltInProviderCatalog.builtInProviders.first { it.provider.id == "google_gemini" }.provider
        val adapter = GeminiCompatibleAdapter(fakeClient)

        val models = adapter.discoverModels(gemini, "AIza_fake_key_9999").getOrThrow()
        assertEquals(1, models.size)
        assertEquals("gemini-2.5-flash", models.first().modelId)
        assertTrue(models.first().isFreeVerified)

        val reply = adapter.sendChat(gemini, "AIza_fake_key_9999", "gemini-2.5-flash", AiRequest("Hello")).getOrThrow()
        assertEquals("Gemini ready!", reply.text)
        assertEquals(14, reply.totalTokens)
    }

    // 7, 8, 9. Strict Zero-Cost Policy: OpenRouter :free check, manual model validation, unknown-cost blocking
    @Test
    fun zeroCostPolicyBlocksPaidUnknownCostAndOpenRouterNonFreeModels() {
        val openRouter = BuiltInProviderCatalog.builtInProviders.first { it.provider.id == "openrouter_free" }.provider
        val openRouterPaid = AiModelEntity(
            providerId = "openrouter_free",
            modelId = "openai/gpt-4o",
            displayName = "GPT-4o",
            isFreeVerified = true // even if wrongly flagged true, OpenRouter policy MUST reject non-:free
        )
        val openRouterFree = AiModelEntity(
            providerId = "openrouter",
            modelId = "meta-llama/llama-3.3-70b-instruct:free",
            displayName = "Llama Free",
            isFreeVerified = true
        )
        assertEquals(CostClassification.PAID_ONLY, FreeCostPolicyValidator.evaluate(openRouter, openRouterPaid).classification)
        assertFalse(FreeCostPolicyValidator.evaluate(openRouter, openRouterPaid).eligibleForAutoRouting)
        assertTrue(FreeCostPolicyValidator.evaluate(openRouter, openRouterFree).eligibleForAutoRouting)

        // Manual model ID verification
        assertTrue(FreeCostPolicyValidator.isKnownVerifiedFreeModel("openrouter_free", openRouter.baseUrl, "qwen/qwen3:free", true))
        assertFalse(FreeCostPolicyValidator.isKnownVerifiedFreeModel("openrouter", openRouter.baseUrl, "anthropic/claude-3.5-sonnet", true))
        assertTrue(FreeCostPolicyValidator.isKnownVerifiedFreeModel("groq", "https://api.groq.com/openai/v1", "llama-3.3-70b-versatile", true))
        assertFalse(FreeCostPolicyValidator.isKnownVerifiedFreeModel("groq", "https://api.groq.com/openai/v1", "some-unknown-model-id", true))
        assertFalse(FreeCostPolicyValidator.isKnownVerifiedFreeModel("custom_1", "https://api.custom.com/v1", "llama-3.3-70b-versatile", false))

        // Unknown-cost model on built-in provider blocked
        val groq = BuiltInProviderCatalog.builtInProviders.first { it.provider.id == "groq" }.provider
        val unverifiedModel = AiModelEntity(
            providerId = "groq",
            modelId = "custom-unverified-model",
            displayName = "Unverified",
            isFreeVerified = false
        )
        assertFalse(FreeCostPolicyValidator.evaluate(groq, unverifiedModel).eligibleForAutoRouting)
        assertEquals(CostClassification.UNKNOWN_COST, FreeCostPolicyValidator.evaluate(groq, unverifiedModel).classification)
    }

    // 4, 5, 10, 11, 16. Routing: missing secrets, invalid key 401, no paid fallback, multi-model fallback, capability guard
    @Test
    fun routingEngineEnforcesZeroCostMultiModelFallbackAndNeverFallsBackToPaid() = runTest {
        val store = InMemorySecretStore()
        val keyManager = ApiKeyManager(store)
        keyManager.saveKey("key_groq", "gsk_primary_12345678")
        keyManager.saveKey("key_cerebras", "csk_backup_12345678")
        keyManager.saveKey("key_paid", "paid_secret_12345678")
        // Note: "key_missing_secret" intentionally has NO secret in store!

        val calledUrls = mutableListOf<String>()
        val fakeClient = FakeHttpClient(
            onPost = { url, _, body ->
                calledUrls.add(url)
                when {
                    url.contains("groq.com") && body.contains("llama-3.3-70b-versatile") ->
                        Result.success(AiHttpResponse(500, """{"error":{"message":"Primary model overloaded"}}"""))
                    url.contains("groq.com") && body.contains("llama-3.1-8b-instant") ->
                        Result.success(AiHttpResponse(429, """{"error":{"message":"Rate limit reached"}}"""))
                    else ->
                        Result.success(
                            AiHttpResponse(
                                statusCode = 200,
                                body = """{"choices":[{"message":{"content":"Fallback succeeded from Cerebras"}}],"usage":{"total_tokens":21}}"""
                            )
                        )
                }
            }
        )

        val engine = AiRoutingEngine(ProviderAdapterRegistry.default(fakeClient), keyManager)

        val groq = BuiltInProviderCatalog.builtInProviders.first { it.provider.id == "groq" }.provider.copy(priorityOrder = 1)
        val cerebras = BuiltInProviderCatalog.builtInProviders.first { it.provider.id == "cerebras" }.provider.copy(priorityOrder = 2)
        val paidProvider = AiProviderEntity(
            id = "paid_example",
            displayName = "Paid Only",
            isBuiltIn = false,
            officialWebsiteUrl = "https://example.com",
            officialDocsUrl = "https://example.com",
            apiKeyPageUrl = "https://example.com",
            baseUrl = "https://paid.example.com/v1",
            modelsEndpoint = "/models",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
            authType = AuthType.BEARER_TOKEN,
            freeTierStatus = FreeTierStatus.PAID_ONLY,
            isEnabled = true,
            priorityOrder = 0
        )

        val keys = listOf(
            AiApiKeyEntity("key_paid", "paid_example", "Paid", "••••5678", isEnabled = true),
            AiApiKeyEntity("key_missing_secret", "groq", "Missing", "••••0000", isEnabled = true),
            AiApiKeyEntity("key_groq", "groq", "Groq Free", "••••5678", isEnabled = true),
            AiApiKeyEntity("key_cerebras", "cerebras", "Cerebras Free", "••••5678", isEnabled = true)
        )
        val models = listOf(
            AiModelEntity(1, "paid_example", "paid-1", "Paid 1", isFreeVerified = true, isEnabled = true, isDefault = true, isDiscovered = true),
            AiModelEntity(2, "groq", "llama-3.3-70b-versatile", "Llama 70B", isFreeVerified = true, isEnabled = true, isDefault = true, isDiscovered = true),
            AiModelEntity(3, "groq", "llama-3.1-8b-instant", "Llama 8B", isFreeVerified = true, isEnabled = true, isDefault = false, isDiscovered = true),
            AiModelEntity(4, "cerebras", "llama-3.3-70b", "Llama 70B", isFreeVerified = true, isEnabled = true, isDefault = true, isDiscovered = true)
        )

        val outcome = engine.routeAndExecute(
            providers = listOf(paidProvider, groq, cerebras),
            keys = keys,
            models = models,
            request = AiRequest("Plan MVP")
        )

        assertTrue(outcome is AiRoutingOutcome.Success)
        val success = outcome as AiRoutingOutcome.Success
        assertEquals("cerebras", success.usedProvider.id)
        assertEquals(CostClassification.FREE_VERIFIED, success.costClassification)
        assertEquals("Fallback succeeded from Cerebras", success.response.text)
        assertEquals(2, success.failedAttempts.size) // Both Groq models failed before Cerebras succeeded
        assertTrue(calledUrls.none { it.contains("paid.example.com") })

        // Unsupported capability (Vision/Tools) blocked before any network call
        val visionOutcome = engine.routeAndExecute(
            providers = listOf(groq),
            keys = keys,
            models = models,
            request = AiRequest("Analyze image", requireVision = true)
        )
        assertTrue(visionOutcome is AiRoutingOutcome.Failure)
        assertEquals("ai_capability_unsupported", (visionOutcome as AiRoutingOutcome.Failure).errorKey)

        // When all free providers fail (401 invalid key), NEVER falls back to paid provider
        val allFailClient = FakeHttpClient(
            onPost = { url, _, _ ->
                assertFalse("Must never call paid provider!", url.contains("paid.example.com"))
                Result.success(AiHttpResponse(401, """{"error":{"message":"Invalid API key"}}"""))
            }
        )
        val failEngine = AiRoutingEngine(ProviderAdapterRegistry.default(allFailClient), keyManager)
        val failOutcome = failEngine.routeAndExecute(
            providers = listOf(paidProvider, groq),
            keys = keys,
            models = models,
            request = AiRequest("Test no paid fallback")
        )
        assertTrue(failOutcome is AiRoutingOutcome.Failure)
        assertEquals("ai_all_providers_failed", (failOutcome as AiRoutingOutcome.Failure).errorKey)
        assertEquals(ProviderHealthStatus.INVALID_KEY, (failOutcome as AiRoutingOutcome.Failure).failedAttempts.first().status)
    }
}
