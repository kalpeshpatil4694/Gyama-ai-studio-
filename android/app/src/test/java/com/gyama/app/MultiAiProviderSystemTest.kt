package com.gyama.app

import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.AiHttpResponse
import com.gyama.app.core.ai.AiRequest
import com.gyama.app.core.ai.AiRoutingEngine
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.ApiFormat
import com.gyama.app.core.ai.AuthType
import com.gyama.app.core.ai.BuiltInProviderCatalog
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.GeminiCompatibleAdapter
import com.gyama.app.core.ai.OpenAiCompatibleAdapter
import com.gyama.app.core.ai.ProviderAdapterRegistry
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.ai.ProviderSecurityValidator
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.SecretKeyStore
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiAiProviderSystemTest {

    private class InMemorySecretStore : SecretKeyStore {
        private val map = mutableMapOf<String, String>()
        override fun putSecret(keyId: String, secret: String) { map[keyId] = secret }
        override fun getSecret(keyId: String): String? = map[keyId]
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

    @Test
    fun securityValidatorRejectsHttpAndLocalHosts() {
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("http://api.groq.com/openai/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://localhost:8080/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://127.0.0.1/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://192.168.1.5/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://10.0.0.2/v1").isValid)
        assertFalse(ProviderSecurityValidator.validateHttpsUrl("https://172.16.0.1/v1").isValid)
        assertTrue(ProviderSecurityValidator.validateHttpsUrl("https://api.groq.com/openai/v1").isValid)
    }

    @Test
    fun securityValidatorBlocksHeaderInjectionAndStripsSecrets() {
        assertFalse(
            ProviderSecurityValidator.validateCustomHeaders(mapOf("X-Test" to "abc\r\nInjected: 1")).isValid
        )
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
    fun apiKeyManagerEncryptsMasksAndDeletesCleanly() {
        val store = InMemorySecretStore()
        val manager = ApiKeyManager(store)

        assertTrue(manager.saveKey("k1", "short").isFailure)
        assertTrue(manager.saveKey("k1", "valid_key\nwith_newline").isFailure)

        val saved = manager.saveKey("k1", "gsk_test_1234567890abcd")
        assertTrue(saved.isSuccess)
        assertEquals("••••abcd", saved.getOrNull())
        assertTrue(manager.hasKey("k1"))

        manager.deleteKey("k1")
        assertFalse(manager.hasKey("k1"))
        assertNull(store.getSecret("k1"))
    }

    @Test
    fun builtInCatalogContainsVerifiedProvidersWithBilingualGuides() {
        assertTrue(BuiltInProviderCatalog.builtInProviders.size >= 5)
        for (spec in BuiltInProviderCatalog.builtInProviders) {
            assertTrue(ProviderSecurityValidator.validateHttpsUrl(spec.provider.baseUrl).isValid)
            assertTrue(spec.provider.apiKeyPageUrl.startsWith("https://"))
            assertTrue(spec.starterModels.isNotEmpty())
            assertTrue(spec.setupGuide.stepsEn.isNotEmpty())
            assertTrue(spec.setupGuide.stepsMr.isNotEmpty())
        }
    }

    @Test
    fun openAiAdapterDiscoversModelsAndParsesChat() = runTest {
        val fakeClient = FakeHttpClient(
            onGet = { url, headers ->
                assertTrue(url.endsWith("/models"))
                assertEquals("Bearer gsk_fake_key_1234", headers["Authorization"])
                Result.success(
                    AiHttpResponse(
                        statusCode = 200,
                        body = """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}""",
                        headers = mapOf("x-ratelimit-remaining-requests" to "999")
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

        val health = adapter.testConnection(groq, "gsk_fake_key_1234", null)
        assertEquals(ProviderHealthStatus.CONNECTED, health.status)
        assertNotNull(health.quotaHeader)

        val models = adapter.discoverModels(groq, "gsk_fake_key_1234").getOrThrow()
        assertEquals(1, models.size)
        assertEquals("llama-3.3-70b-versatile", models.first().modelId)

        val reply = adapter.sendChat(groq, "gsk_fake_key_1234", "llama-3.3-70b-versatile", AiRequest("Hi")).getOrThrow()
        assertEquals("Namaskar Kalpesh", reply.text)
        assertEquals(17, reply.totalTokens)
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

        val reply = adapter.sendChat(gemini, "AIza_fake_key_9999", "gemini-2.5-flash", AiRequest("Hello")).getOrThrow()
        assertEquals("Gemini ready!", reply.text)
        assertEquals(14, reply.totalTokens)
    }

    @Test
    fun routingEngineEnforcesZeroCostAndFallsBackOnRateLimit() = runTest {
        val store = InMemorySecretStore()
        val keyManager = ApiKeyManager(store)
        keyManager.saveKey("key_groq", "gsk_primary_12345678")
        keyManager.saveKey("key_cerebras", "csk_backup_12345678")
        keyManager.saveKey("key_paid", "paid_secret_12345678")

        val fakeClient = FakeHttpClient(
            onPost = { url, _, _ ->
                if (url.contains("groq.com")) {
                    Result.success(
                        AiHttpResponse(
                            statusCode = 429,
                            body = """{"error":{"message":"Rate limit reached"}}"""
                        )
                    )
                } else {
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
            baseUrl = "https://api.example.com/v1",
            modelsEndpoint = "/models",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
            authType = AuthType.BEARER_TOKEN,
            freeTierStatus = FreeTierStatus.PAID_ONLY,
            isEnabled = true,
            priorityOrder = 0
        )

        assertFalse(engine.isProviderEligibleForZeroCost(paidProvider))
        assertTrue(engine.isProviderEligibleForZeroCost(groq))

        val keys = listOf(
            AiApiKeyEntity("key_paid", "paid_example", "Paid", "••••5678", isEnabled = true),
            AiApiKeyEntity("key_groq", "groq", "Groq Free", "••••5678", isEnabled = true),
            AiApiKeyEntity("key_cerebras", "cerebras", "Cerebras Free", "••••5678", isEnabled = true)
        )
        val models = listOf(
            AiModelEntity(1, "paid_example", "paid-1", "Paid 1", isEnabled = true, isDefault = true),
            AiModelEntity(2, "groq", "llama-3.3-70b-versatile", "Llama 70B", isEnabled = true, isDefault = true),
            AiModelEntity(3, "cerebras", "llama-3.3-70b", "Llama 70B", isEnabled = true, isDefault = true)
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
        assertEquals("Fallback succeeded from Cerebras", success.response.text)
        assertEquals(1, success.failedAttempts.size)
        assertEquals(ProviderHealthStatus.RATE_LIMITED, success.failedAttempts.first().status)
    }
}
