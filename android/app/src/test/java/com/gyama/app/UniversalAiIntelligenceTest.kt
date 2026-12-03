package com.gyama.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.AiHttpResponse
import com.gyama.app.core.ai.AiRequest
import com.gyama.app.core.ai.AiRoutingEngine
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.ai.ApiFormat
import com.gyama.app.core.ai.AuthType
import com.gyama.app.core.ai.EntitlementPlanType
import com.gyama.app.core.ai.EntitlementVerificationStatus
import com.gyama.app.core.ai.ModelAvailabilityStatus
import com.gyama.app.core.ai.ModelPolicyEngine
import com.gyama.app.core.ai.ProviderAdapterRegistry
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.ai.ProviderIdentifier
import com.gyama.app.core.ai.QuotaSourceType
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.SecretKeyStore
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.AiEntitlementEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.repository.AiProviderRepository
import com.gyama.app.data.repository.CustomProviderInput
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.Executor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UniversalAiIntelligenceTest {

    private lateinit var context: Context

    private class PersistentMemorySecretStore : SecretKeyStore {
        val backing = mutableMapOf<String, String>()
        override fun isAvailable(): Boolean = true
        override fun putSecret(keyId: String, secret: String) { backing[keyId] = secret }
        override fun getSecret(keyId: String): String? = backing[keyId]
        override fun removeSecret(keyId: String) { backing.remove(keyId) }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() = Unit

    private fun buildInMemoryDb(): GyamaDatabase {
        val direct = Executor(Runnable::run)
        return Room.inMemoryDatabaseBuilder(context, GyamaDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(direct)
            .setTransactionExecutor(direct)
            .build()
    }

    // Scenarios 1, 2, 5, 6, 7: Valid/Invalid key, Provider discovery, Auto + Manual model discovery, Dedup
    @Test
    fun universalKeyOnboardingDiscoveryManualModelsAndDuplicatePrevention() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> {
                return when {
                    url.contains("generativelanguage.googleapis.com") && headers["x-goog-api-key"] == "AIzaValidGeminiKey1234" ->
                        Result.success(
                            AiHttpResponse(
                                200,
                                """{"models":[
                                    {"name":"models/gemini-2.5-flash","displayName":"Gemini 2.5 Flash","inputTokenLimit":1048576,"outputTokenLimit":65536,"supportedGenerationMethods":["generateContent"]},
                                    {"name":"models/gemini-2.5-pro","displayName":"Gemini 2.5 Pro","inputTokenLimit":1048576,"outputTokenLimit":65536,"supportedGenerationMethods":["generateContent"]}
                                ]}"""
                            )
                        )
                    url.contains("api.groq.com") ->
                        Result.success(AiHttpResponse(401, """{"error":{"message":"Invalid API key"}}"""))
                    else ->
                        Result.success(AiHttpResponse(401, """{"error":{"message":"Unauthorized"}}"""))
                }
            }

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"candidates":[{"content":{"parts":[{"text":"OK"}]}}]}"""))
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()

            // 1 & 5: Valid Gemini key auto-identified, validated, and models discovered
            val validOutcome = repo.submitUniversalApiKey("AIzaValidGeminiKey1234", "Main Gemini").getOrThrow()
            assertEquals("google_gemini", validOutcome.providerId)
            assertEquals(ProviderHealthStatus.CONNECTED, validOutcome.healthCheck.status)

            // 2: Invalid key properly classified INVALID_KEY
            val invalidOutcome = repo.submitUniversalApiKey("gsk_invalid_12345678", "Bad Groq").getOrThrow()
            assertEquals("groq", invalidOutcome.providerId)
            assertEquals(ProviderHealthStatus.INVALID_KEY, invalidOutcome.healthCheck.status)

            // 6 & 7: Manual model addition & duplicate prevention
            repo.addManualModel("google_gemini", "gemini-2.5-flash", "Duplicate Test")
            repo.addManualModel("google_gemini", "custom-manual-model", "Manual Model")
            val geminiModels = db.aiModelDao().getModelsForProvider("google_gemini")
            assertEquals(1, geminiModels.count { it.modelId == "gemini-2.5-flash" })
            assertTrue(geminiModels.any { it.modelId == "custom-manual-model" })
        } finally {
            db.close()
        }
    }

    // Scenarios 3, 4, 22, 23: Multi-provider, multi-key, key replace/delete state sync, app restart persistence
    @Test
    fun keyReplacementDeletionAndAppRestartPreserveEncryptedKeysAndReconcileHealth() = runTest {
        val dbName = "gyama_restart_ai_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile"}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"choices":[{"message":{"content":"Hi"}}]}"""))
        }

        val db1 = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val repo1 = AiProviderRepository(db1, keyManager, ProviderAdapterRegistry.default(mockHttp))
        repo1.seedBuiltInCatalogIfNeeded()

        // Multiple keys on Groq + key on Cerebras
        val key1 = repo1.addApiKey("groq", "Key 1", "gsk_first_key_12345", autoVerify = true).getOrThrow()
        val key2 = repo1.addApiKey("groq", "Key 2", "gsk_second_key_67890", autoVerify = true).getOrThrow()
        repo1.addApiKey("cerebras", "Cerebras Key", "csk_cerebras_12345", autoVerify = true).getOrThrow()

        assertEquals(ProviderHealthStatus.CONNECTED, db1.aiProviderDao().getProviderById("groq")!!.healthStatus)
        assertEquals(ProviderHealthStatus.CONNECTED, db1.aiProviderDao().getProviderById("cerebras")!!.healthStatus)

        // Replace key1 -> key health resets to NOT_CONNECTED; deleting all keys on groq MUST reconcile provider to NOT_CONNECTED
        val replaced = repo1.replaceApiKey(key1, "gsk_replaced_99999").getOrThrow()
        assertEquals("••••9999", replaced.maskedHint)
        assertEquals(ProviderHealthStatus.NOT_CONNECTED, replaced.healthStatus)

        repo1.deleteApiKey(replaced)
        repo1.deleteApiKey(key2)
        val groqAfterDelete = db1.aiProviderDao().getProviderById("groq")!!
        assertEquals(ProviderHealthStatus.NOT_CONNECTED, groqAfterDelete.healthStatus)
        val testAfterDelete = repo1.testProviderConnection("groq")
        assertEquals(ProviderHealthStatus.NOT_CONNECTED, testAfterDelete.status)
        assertTrue(testAfterDelete.message.contains("Add an API key first"))
        db1.close()

        // 22: Simulate app restart: reopen DB with same PersistentMemorySecretStore
        val db2 = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        try {
            val repo2 = AiProviderRepository(db2, keyManager, ProviderAdapterRegistry.default(mockHttp))
            val bundles = repo2.observeProviderBundles().first()
            val cerebrasBundle = bundles.first { it.provider.id == "cerebras" }
            val groqBundle = bundles.first { it.provider.id == "groq" }
            assertEquals(1, cerebrasBundle.activeKeyCount)
            assertEquals(ProviderHealthStatus.CONNECTED, cerebrasBundle.effectiveHealthStatus)
            assertEquals(0, groqBundle.activeKeyCount)
            assertEquals(ProviderHealthStatus.NOT_CONNECTED, groqBundle.effectiveHealthStatus)
        } finally {
            db2.close()
            context.deleteDatabase(dbName)
        }
    }

    // Scenarios 8, 9, 10, 11, 12, 13, 14, 15, 16: Policy matrix (free quota on paid-priced model, unknown checking, subscriptions, credits, paid caps)
    @Test
    fun policyEngineSeparatesPublicPricingFreeQuotaSubscriptionsCreditsAndPaidCaps() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)
        try {
            val repo = AiProviderRepository(db, keyManager)
            repo.seedBuiltInCatalogIfNeeded()

            // 8: Paid-priced model (Gemini 2.5 Flash has $0.15/$0.60 public price) with Free Quota -> READY_FREE_QUOTA
            val gemini = db.aiProviderDao().getProviderById("google_gemini")!!
            val geminiFlash = db.aiModelDao().findByProviderAndModelId("google_gemini", "gemini-2.5-flash")!!
            val eval8 = ModelPolicyEngine.evaluateModel(gemini, geminiFlash, hasValidKey = true)
            assertEquals(ModelAvailabilityStatus.READY_FREE_QUOTA, eval8.status)
            assertTrue(eval8.eligibleForAutoRouting)
            assertFalse(eval8.isBillable)
            assertTrue(eval8.publicPricing.isPricingKnown)

            // 10: Custom provider with unknown pricing -> UNKNOWN_CHECKING (not permanently blocked as PAID_ONLY)
            val customId = repo.addCustomProvider(
                CustomProviderInput(
                    displayName = "Custom Lab",
                    baseUrl = "https://api.customlab.example/v1",
                    modelsEndpoint = "/models",
                    apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                    authType = AuthType.BEARER_TOKEN,
                    customAuthHeaderName = "",
                    customHeadersRaw = "",
                    initialModelId = "lab-model-1"
                )
            ).getOrThrow()
            val customProv = db.aiProviderDao().getProviderById(customId)!!
            val customModel = db.aiModelDao().findByProviderAndModelId(customId, "lab-model-1")!!
            val eval10 = ModelPolicyEngine.evaluateModel(customProv, customModel, hasValidKey = true)
            assertEquals(ModelAvailabilityStatus.UNKNOWN_CHECKING, eval10.status)
            assertFalse(eval10.eligibleForAutoRouting)

            // 11 & 12: Subscription verified vs user-declared unverified
            val openai = db.aiProviderDao().getProviderById("openai")!!
            val gpt4oMini = db.aiModelDao().findByProviderAndModelId("openai", "gpt-4o-mini")!!
            val eval15 = ModelPolicyEngine.evaluateModel(openai, gpt4oMini, hasValidKey = true)
            assertEquals(ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED, eval15.status)
            assertFalse(eval15.eligibleForAutoRouting)

            val subVerified = AiEntitlementEntity(
                providerId = "openai",
                planType = EntitlementPlanType.SUBSCRIPTION,
                planName = "Org API Plan",
                verificationSource = "API",
                verificationStatus = EntitlementVerificationStatus.API_VERIFIED
            )
            val eval11 = ModelPolicyEngine.evaluateModel(openai, gpt4oMini, listOf(subVerified), hasValidKey = true)
            assertEquals(ModelAvailabilityStatus.READY_SUBSCRIPTION, eval11.status)
            assertTrue(eval11.eligibleForAutoRouting)

            val subDeclared = subVerified.copy(verificationStatus = EntitlementVerificationStatus.USER_DECLARED_NOT_VERIFIED)
            val eval12 = ModelPolicyEngine.evaluateModel(openai, gpt4oMini, listOf(subDeclared), hasValidKey = true)
            assertEquals(ModelAvailabilityStatus.READY_SUBSCRIPTION, eval12.status)
            assertEquals(EntitlementVerificationStatus.USER_DECLARED_NOT_VERIFIED, eval12.matchedEntitlement?.verificationStatus)

            // 13 & 14: Credits available vs credits exhausted
            val creditsOk = AiEntitlementEntity(
                providerId = "openai",
                planType = EntitlementPlanType.PREPAID_CREDITS,
                planName = "Prepaid",
                verificationSource = "API",
                verificationStatus = EntitlementVerificationStatus.API_VERIFIED,
                creditsRemainingUsd = 10.0
            )
            val eval13 = ModelPolicyEngine.evaluateModel(openai, gpt4oMini, listOf(creditsOk), hasValidKey = true)
            assertEquals(ModelAvailabilityStatus.READY_CREDITS, eval13.status)
            assertTrue(eval13.eligibleForAutoRouting)

            val creditsZero = creditsOk.copy(creditsRemainingUsd = 0.0)
            val eval14 = ModelPolicyEngine.evaluateModel(openai, gpt4oMini, listOf(creditsZero), hasValidKey = true)
            assertEquals(ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED, eval14.status)
            assertFalse(eval14.eligibleForAutoRouting)

            // 16: Explicit paid approval & spending limit cap enforcement
            val paidAuthorized = openai.copy(paidUsageEnabled = true, paidMaxSpendUsd = 2.0, paidSpentUsd = 0.5)
            val eval16Ok = ModelPolicyEngine.evaluateModel(paidAuthorized, gpt4oMini, hasValidKey = true)
            assertTrue(eval16Ok.eligibleForAutoRouting)
            assertTrue(eval16Ok.isBillable)

            val paidCapReached = paidAuthorized.copy(paidSpentUsd = 2.0)
            val eval16Cap = ModelPolicyEngine.evaluateModel(paidCapReached, gpt4oMini, hasValidKey = true)
            assertFalse(eval16Cap.eligibleForAutoRouting)
        } finally {
            db.close()
        }
    }

    // Scenarios 9, 17, 18, 19, 20, 21, 24, 25: 429 cooldown, metadata refresh preserves usage, quota reset, smart routing & no unauthorized paid fallback
    @Test
    fun routingQuotaProtection429CooldownMetadataRefreshAndResetWorkEndToEnd() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)

        var callCount = 0
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(
                    AiHttpResponse(
                        200,
                        """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072},{"id":"llama-3.1-8b-instant","context_window":131072}]}""",
                        headers = mapOf("x-ratelimit-limit-requests" to "30", "x-ratelimit-remaining-requests" to "29")
                    )
                )

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                callCount++
                return when {
                    url.contains("groq.com") ->
                        Result.success(
                            AiHttpResponse(
                                429,
                                """{"error":{"message":"Rate limit reached"}}""",
                                headers = mapOf("retry-after" to "60")
                            )
                        )
                    url.contains("openai.com") ->
                        Result.failure(AssertionError("Must NEVER fall back to unauthorized paid provider OpenAI!"))
                    else ->
                        Result.success(
                            AiHttpResponse(
                                200,
                                """{"choices":[{"message":{"content":"Cerebras handled it"}}],"usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}""",
                                headers = mapOf("x-ratelimit-remaining-requests" to "99", "x-ratelimit-limit-requests" to "100")
                            )
                        )
                }
            }
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()

            repo.addApiKey("groq", "Groq", "gsk_test_12345678")
            repo.addApiKey("cerebras", "Cerebras", "csk_test_12345678")
            repo.addApiKey("openai", "OpenAI Paid", "sk-proj-paid_12345678")

            // 24: Smart route hits Groq -> 429 -> skips remaining Groq models & falls back to Cerebras (never OpenAI)
            val outcome = repo.sendAiPrompt("Build roadmap", AiTaskType.PROJECT_PLANNING)
            assertTrue(outcome is AiRoutingOutcome.Success)
            val success = outcome as AiRoutingOutcome.Success
            assertEquals("cerebras", success.usedProvider.id)
            assertEquals(ModelAvailabilityStatus.READY_FREE_QUOTA, success.policyStatus)

            // 17: Verify Groq has cooldown recorded & OperationalKnowledge captured structured failure recovery
            val groqUsages = db.aiQuotaUsageDao().getQuotaUsageForProvider("groq")
            assertTrue(groqUsages.any { it.cooldownUntilMillis != null && it.lastErrorCode?.contains("429") == true })
            val knowledge = db.operationalKnowledgeDao().getKnowledgeSnapshot()
            assertTrue(knowledge.any { it.errorCategory == "RATE_LIMIT_429" && it.httpStatus == 429 && it.recoverySucceeded == true })

            // 20: Refresh metadata on Cerebras must NOT reset usage counters
            val beforeRefresh = db.aiProviderDao().getProviderById("cerebras")!!.requestCountEstimate
            assertEquals(1, beforeRefresh)
            repo.discoverModelsForProvider("cerebras")
            val afterRefresh = db.aiProviderDao().getProviderById("cerebras")!!.requestCountEstimate
            assertEquals(1, afterRefresh)

            // 21: QuotaSnapshot accurately reports LIVE_REMAINING_QUOTA on Cerebras and NOT_EXPOSED where omitted
            val cerebrasSnap = repo.quotaManager.buildQuotaSnapshot(
                db.aiProviderDao().getProviderById("cerebras")!!,
                db.aiQuotaUsageDao().getQuotaUsageForProvider("cerebras")
            )
            assertEquals(QuotaSourceType.LIVE_REMAINING_QUOTA, cerebrasSnap.remainingRequests.sourceType)
            assertEquals(QuotaSourceType.NOT_EXPOSED, cerebrasSnap.remainingTokens.sourceType)

            // 18 & 19 & 25: Disable free providers -> only unauthorized OpenAI remains -> MUST fail without calling OpenAI
            repo.toggleProviderEnabled(db.aiProviderDao().getProviderById("groq")!!, false)
            repo.toggleProviderEnabled(db.aiProviderDao().getProviderById("cerebras")!!, false)
            val noPaidFallback = repo.sendAiPrompt("Should not call OpenAI", AiTaskType.GENERAL_CHAT)
            assertTrue(noPaidFallback is AiRoutingOutcome.Failure)
            assertTrue((noPaidFallback as AiRoutingOutcome.Failure).requiresPaidApproval)

            // 19: Unsupported capability check
            val engine = AiRoutingEngine(ProviderAdapterRegistry.default(mockHttp), keyManager)
            val unsupported = engine.routeAndExecute(
                providers = db.aiProviderDao().getAllProvidersSnapshot(),
                keys = db.aiApiKeyDao().getAllKeysSnapshot(),
                models = db.aiModelDao().getAllModelsSnapshot(),
                request = AiRequest("Describe photo", requireVision = true)
            )
            assertTrue(unsupported is AiRoutingOutcome.Failure)
            assertEquals("ai_capability_unsupported", (unsupported as AiRoutingOutcome.Failure).errorKey)

            // Verify ProviderIdentifier covers multiple providers cleanly
            assertEquals("anthropic", ProviderIdentifier.identifyFromApiKey("sk-ant-12345").first().providerId)
            assertEquals("openrouter_free", ProviderIdentifier.identifyFromApiKey("sk-or-12345").first().providerId)
            assertEquals("github_models", ProviderIdentifier.identifyFromApiKey("github_pat_12345").first().providerId)
            assertEquals("nvidia_nim", ProviderIdentifier.identifyFromApiKey("nvapi-12345").first().providerId)
        } finally {
            db.close()
        }
    }
}
