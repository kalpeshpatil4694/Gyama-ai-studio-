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
import com.gyama.app.core.ai.ModelErrorBucket
import com.gyama.app.core.ai.ModelErrorBucketClassifier
import com.gyama.app.core.ai.ModelIntelligenceState
import com.gyama.app.core.ai.ModelPolicyEngine
import com.gyama.app.core.ai.ModelRegistrationProfileCodec
import com.gyama.app.core.ai.OnboardingStage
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
import com.gyama.app.ui.viewmodel.ModelIntelligenceFilter
import com.gyama.app.ui.viewmodel.matchesIntelligenceFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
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

    @Test
    fun dynamicDiscoveryAllowsGptOss120BExcludesNonChatProbesTopModelOnceAndDetectsRetirement() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)

        var includeLegacyModel = true
        var inferenceProbeCalls = 0
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> {
                val payload = if (includeLegacyModel) {
                    """{"data":[
                        {"id":"openai/gpt-oss-120b","context_window":131072},
                        {"id":"llama-3.3-70b-versatile","context_window":131072},
                        {"id":"whisper-large-v3-turbo"},
                        {"id":"playai-tts"}
                    ]}"""
                } else {
                    """{"data":[
                        {"id":"openai/gpt-oss-120b","context_window":131072},
                        {"id":"whisper-large-v3-turbo"}
                    ]}"""
                }
                return Result.success(AiHttpResponse(200, payload))
            }

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                inferenceProbeCalls++
                return Result.success(
                    AiHttpResponse(
                        200,
                        """{"choices":[{"message":{"content":"OK"}}],"usage":{"prompt_tokens":4,"completion_tokens":1,"total_tokens":5}}"""
                    )
                )
            }
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()

            val outcome = repo.submitUniversalApiKey("gsk_dynamic_oss_12345", "Groq Dynamic").getOrThrow()
            assertEquals("groq", outcome.providerId)
            assertEquals(1, inferenceProbeCalls)
            assertTrue(outcome.healthCheck.inferenceSucceeded)

            val bundleAfterOnboard = repo.observeProviderBundles().first().first { it.provider.id == "groq" }
            val gptOss = bundleAfterOnboard.models.first { it.modelId == "openai/gpt-oss-120b" }
            assertTrue(gptOss.isChatCapable)
            assertTrue(gptOss.isFreeVerified)
            assertEquals(true, gptOss.freeTierEligible)

            val whisper = bundleAfterOnboard.models.first { it.modelId == "whisper-large-v3-turbo" }
            val tts = bundleAfterOnboard.models.first { it.modelId == "playai-tts" }
            assertFalse(whisper.isChatCapable)
            assertFalse(whisper.isEnabled)
            assertFalse(tts.isChatCapable)
            assertEquals(
                ModelIntelligenceState.UNSUPPORTED_CAPABILITY,
                bundleAfterOnboard.modelEvaluations[whisper.modelId]?.intelligenceState
            )

            // Verify exactly one model got ACTIVE from the 1-shot probe and non-probed chat model stays CHECKING
            assertEquals(1, bundleAfterOnboard.activeInferenceModelCount)
            val nonProbedSibling = bundleAfterOnboard.models.first {
                it.isChatCapable && it.lastSuccessfulInferenceAt == null
            }
            assertEquals(
                ModelIntelligenceState.CHECKING,
                bundleAfterOnboard.modelEvaluations[nonProbedSibling.modelId]?.intelligenceState
            )
            // Headers omitted quota -> quotaExposed must be false, while verified-free model stays READY_FREE_QUOTA
            val gptOssAfterOnboard = bundleAfterOnboard.modelEvaluations[gptOss.modelId]
            assertFalse(gptOssAfterOnboard?.quotaExposed ?: true)
            assertEquals(ModelAvailabilityStatus.READY_FREE_QUOTA, gptOssAfterOnboard?.status)
            assertTrue(gptOssAfterOnboard?.eligibleForAutoRouting ?: false)
            assertTrue(gptOss.supportsReasoning)

            // Now remove llama-3.3-70b-versatile from /models -> must be flagged MODEL_RETIRED / BLOCKED
            includeLegacyModel = false
            repo.discoverModelsForProvider("groq").getOrThrow()
            val bundleAfterRetire = repo.observeProviderBundles().first().first { it.provider.id == "groq" }
            val retired = bundleAfterRetire.models.firstOrNull { it.modelId == "llama-3.3-70b-versatile" }
            assertNotNull(retired)
            assertFalse(retired!!.isEnabled)
            assertEquals("MODEL_RETIRED", retired.lastErrorCategory)
            assertFalse(retired.retryEligible)
            assertEquals(
                ModelIntelligenceState.BLOCKED,
                bundleAfterRetire.modelEvaluations["llama-3.3-70b-versatile"]?.intelligenceState
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun singleModelFailuresIsolateHealthySiblingsRecoverContextOverflowAndRespectIntelligenceFilters() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                when {
                    url.contains("openrouter.ai") ->
                        Result.success(
                            AiHttpResponse(
                                200,
                                """{"data":[
                                    {"id":"openai/gpt-4o","context_length":128000,"pricing":{"prompt":"0.0000025","completion":"0.00001"}},
                                    {"id":"openai/gpt-oss-120b:free","context_length":131072,"pricing":{"prompt":"0","completion":"0"}}
                                ]}"""
                            )
                        )
                    else ->
                        Result.success(
                            AiHttpResponse(
                                200,
                                """{"data":[
                                    {"id":"llama-3.3-70b-versatile","context_window":8192},
                                    {"id":"openai/gpt-oss-120b","context_window":131072}
                                ]}"""
                            )
                        )
                }

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val requestedModel = runCatching { JSONObject(jsonBody).optString("model") }.getOrDefault("")
                return when (requestedModel) {
                    "llama-3.3-70b-versatile" ->
                        Result.success(
                            AiHttpResponse(
                                400,
                                """{"error":{"message":"Please reduce the length of the messages; maximum context length exceeded"}}"""
                            )
                        )
                    "openai/gpt-oss-120b" ->
                        Result.success(
                            AiHttpResponse(
                                200,
                                """{"choices":[{"message":{"content":"Recovered on GPT OSS 120B"}}],"usage":{"prompt_tokens":12,"completion_tokens":8,"total_tokens":20}}"""
                            )
                        )
                    else ->
                        Result.success(AiHttpResponse(404, """{"error":{"message":"Model not found"}}"""))
                }
            }
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()

            repo.addApiKey("groq", "Groq Key", "gsk_isolate_test_12345")
            repo.discoverModelsForProvider("groq").getOrThrow()
            repo.addApiKey("openrouter_free", "OR Key", "sk-or-isolate_12345")
            repo.discoverModelsForProvider("openrouter_free").getOrThrow()

            // Verify OpenRouter paid non-:free model stays blocked as PAID_APPROVAL_REQUIRED
            val orBundle = repo.observeProviderBundles().first().first { it.provider.id == "openrouter_free" }
            assertEquals(
                ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED,
                orBundle.modelEvaluations["openai/gpt-4o"]?.status
            )
            assertEquals(
                ModelAvailabilityStatus.READY_FREE_QUOTA,
                orBundle.modelEvaluations["openai/gpt-oss-120b:free"]?.status
            )

            // Default Groq model hits CONTEXT_LENGTH_EXCEEDED -> must fail over on SAME provider to larger-context openai/gpt-oss-120b
            val outcome = repo.sendAiPrompt("Long planning brief", AiTaskType.PROJECT_PLANNING)
            assertTrue(outcome is AiRoutingOutcome.Success)
            val success = outcome as AiRoutingOutcome.Success
            assertEquals("groq", success.usedProvider.id)
            assertEquals("openai/gpt-oss-120b", success.usedModel.modelId)
            assertTrue(success.failedAttempts.any { it.modelId == "llama-3.3-70b-versatile" && it.errorCategory == "CONTEXT_LENGTH_EXCEEDED" })

            val groqBundle = repo.observeProviderBundles().first().first { it.provider.id == "groq" }
            assertEquals(ProviderHealthStatus.CONNECTED, groqBundle.effectiveHealthStatus)
            val gptOssEval = groqBundle.modelEvaluations["openai/gpt-oss-120b"]
            val failedSmallCtxEval = groqBundle.modelEvaluations["llama-3.3-70b-versatile"]
            assertEquals(ModelIntelligenceState.ACTIVE, gptOssEval?.intelligenceState)
            assertTrue((gptOssEval?.successCount ?: 0) >= 1)
            assertEquals("CONTEXT_LENGTH_EXCEEDED", failedSmallCtxEval?.lastErrorCategory)
            assertTrue(matchesIntelligenceFilter(gptOssEval, ModelIntelligenceFilter.ACTIVE))
            assertTrue(matchesIntelligenceFilter(orBundle.modelEvaluations["openai/gpt-4o"], ModelIntelligenceFilter.PAID_OR_CREDITS))
        } finally {
            db.close()
        }
    }

    @Test
    fun killSwitchSpendCapAndQuotaHeaderExposureEnforceZeroCostAndSafeFallback() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)
        var paidCalls = 0

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"gpt-4o-mini"}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                if (url.contains("openai.com")) {
                    paidCalls++
                    return Result.success(
                        AiHttpResponse(
                            200,
                            """{"choices":[{"message":{"content":"Paid response"}}],"usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}"""
                        )
                    )
                }
                val model = runCatching { JSONObject(jsonBody).optString("model") }.getOrDefault("")
                return when {
                    model == "large-ctx-target" ->
                        Result.success(
                            AiHttpResponse(
                                200,
                                """{"choices":[{"message":{"content":"Large context ok"}}],"usage":{"prompt_tokens":10,"completion_tokens":5,"total_tokens":15}}""",
                                headers = mapOf("x-ratelimit-remaining-requests" to "42", "x-ratelimit-limit-requests" to "50")
                            )
                        )
                    else ->
                        Result.success(
                            AiHttpResponse(
                                400,
                                """{"error":{"message":"maximum context length exceeded"}}"""
                            )
                        )
                }
            }
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()
            repo.addApiKey("openai", "OpenAI Paid Key", "sk-proj-paid_cap_12345")

            // Paid usage is OFF by default -> zero network calls to OpenAI
            val blockedByDefault = repo.sendAiPrompt("Hello paid", AiTaskType.GENERAL_CHAT)
            assertTrue(blockedByDefault is AiRoutingOutcome.Failure)
            assertTrue((blockedByDefault as AiRoutingOutcome.Failure).requiresPaidApproval)
            assertEquals(0, paidCalls)

            // Authorize provider spend cap ($1.00) -> explicit paid call succeeds
            repo.setProviderPaidPolicy("openai", enabled = true, maxSpendUsd = 1.0)
            val paidAllowed = repo.sendAiPrompt("Hello authorized", AiTaskType.GENERAL_CHAT, allowBillableExecution = true)
            assertTrue(paidAllowed is AiRoutingOutcome.Success)
            assertEquals(1, paidCalls)

            // Simulate cap reached -> blocked cleanly with zero additional paid call
            val openaiProvider = db.aiProviderDao().getProviderById("openai")!!
            db.aiProviderDao().updateProvider(openaiProvider.copy(paidSpentUsd = 1.0))
            val capBlocked = repo.sendAiPrompt("Over cap", AiTaskType.GENERAL_CHAT, allowBillableExecution = true)
            assertTrue(capBlocked is AiRoutingOutcome.Failure)
            assertEquals(1, paidCalls)

            // Re-open cap & approve model, then trigger Kill Switch -> must disable both & block immediately
            db.aiProviderDao().updateProvider(openaiProvider.copy(paidUsageEnabled = true, paidMaxSpendUsd = 5.0, paidSpentUsd = 0.2))
            val gpt4oMini = db.aiModelDao().findByProviderAndModelId("openai", "gpt-4o-mini")!!
            repo.setModelPaidApproval(gpt4oMini, approved = true, maxSpendUsd = 3.0)
            repo.disableAllPaidUsageImmediately()

            val afterKillSwitch = repo.sendAiPrompt("After kill switch", AiTaskType.GENERAL_CHAT, allowBillableExecution = true)
            assertTrue(afterKillSwitch is AiRoutingOutcome.Failure)
            assertTrue((afterKillSwitch as AiRoutingOutcome.Failure).requiresPaidApproval)
            assertEquals(1, paidCalls)
            assertFalse(db.aiProviderDao().getProviderById("openai")!!.paidUsageEnabled)
            assertFalse(db.aiModelDao().findByProviderAndModelId("openai", "gpt-4o-mini")!!.paidUsageApproved)

            // Also verify exposed quota headers flip quotaExposed=true while unexposed stays false & large-context beyond 8 small candidates succeeds
            val engine = AiRoutingEngine(ProviderAdapterRegistry.default(mockHttp), keyManager, repo.quotaManager)
            keyManager.saveKey("key_big_free", "gsk_big_free_12345678")
            val groqProv = db.aiProviderDao().getProviderById("groq")!!.copy(isEnabled = true)
            val smallModels = (1..9).map { idx ->
                AiModelEntity(
                    id = 100L + idx,
                    providerId = "groq",
                    modelId = "small-ctx-$idx",
                    displayName = "A Small $idx",
                    contextWindow = 4096,
                    isFreeVerified = true,
                    freeTierEligible = true,
                    isEnabled = true
                )
            }
            val largeModel = AiModelEntity(
                id = 200L,
                providerId = "groq",
                modelId = "large-ctx-target",
                displayName = "Z Large Target",
                contextWindow = 131072,
                isFreeVerified = true,
                freeTierEligible = true,
                isEnabled = true
            )
            val failoverOutcome = engine.routeAndExecute(
                providers = listOf(groqProv),
                keys = listOf(com.gyama.app.data.local.entity.AiApiKeyEntity("key_big_free", "groq", "Big Free", "••••5678")),
                models = smallModels + largeModel,
                request = AiRequest("Needs large context")
            )
            assertTrue(failoverOutcome is AiRoutingOutcome.Success)
            assertEquals("large-ctx-target", (failoverOutcome as AiRoutingOutcome.Success).usedModel.modelId)

            val noHeaderEval = ModelPolicyEngine.evaluateModel(groqProv, largeModel, hasValidKey = true)
            assertFalse(noHeaderEval.quotaExposed)
            val withHeaderUsage = com.gyama.app.data.local.entity.AiQuotaUsageEntity(
                providerId = "groq",
                keyId = "key_big_free",
                modelId = "large-ctx-target",
                periodKey = "2026-12-03",
                providerRemainingRequests = 42,
                providerLimitRequests = 50
            )
            val withHeaderEval = ModelPolicyEngine.evaluateModel(groqProv, largeModel, usageRecords = listOf(withHeaderUsage), hasValidKey = true)
            assertTrue(withHeaderEval.quotaExposed)
        } finally {
            db.close()
        }
    }

    @Test
    fun catalogRetirementDisablesSeededModelsAndPreservesUnexposedQuotaFreeRouting() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)
        var includeVersatile = true

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> {
                val payload = if (includeVersatile) {
                    """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072},{"id":"openai/gpt-oss-120b","context_window":131072}]}"""
                } else {
                    """{"data":[{"id":"openai/gpt-oss-120b","context_window":131072}]}"""
                }
                // Deliberately omit x-ratelimit-* headers even though Groq has static catalog rpmLimit/rpdLimit
                return Result.success(AiHttpResponse(200, payload))
            }

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"choices":[{"message":{"content":"OK"}}]}"""))
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()
            repo.addApiKey("groq", "Groq Key", "gsk_retire_reg_12345", autoVerify = false)
            repo.addManualModel("groq", "user-pinned-manual", "Manual Pin")
            repo.discoverModelsForProvider("groq").getOrThrow()

            val initialBundle = repo.observeProviderBundles().first().first { it.provider.id == "groq" }
            val versatile = initialBundle.models.first { it.modelId == "llama-3.3-70b-versatile" }
            assertTrue(versatile.isDiscovered)
            val ossEval = initialBundle.modelEvaluations["openai/gpt-oss-120b"]
            assertFalse(ossEval?.quotaExposed ?: true)
            assertTrue(ossEval?.remainingQuotaSummary?.contains("NOT EXPOSED") == true)
            assertEquals(ModelAvailabilityStatus.READY_FREE_QUOTA, ossEval?.status)
            assertTrue(ossEval?.eligibleForAutoRouting ?: false)

            // Remove starter model from /models -> must be disabled & marked MODEL_RETIRED, while manual pin stays untouched
            includeVersatile = false
            repo.discoverModelsForProvider("groq").getOrThrow()
            val retiredBundle = repo.observeProviderBundles().first().first { it.provider.id == "groq" }
            val retiredVersatile = retiredBundle.models.first { it.modelId == "llama-3.3-70b-versatile" }
            val manualPin = retiredBundle.models.first { it.modelId == "user-pinned-manual" }
            assertFalse(retiredVersatile.isEnabled)
            assertEquals("MODEL_RETIRED", retiredVersatile.lastErrorCategory)
            assertFalse(retiredVersatile.retryEligible)
            assertEquals(ModelIntelligenceState.BLOCKED, retiredBundle.modelEvaluations["llama-3.3-70b-versatile"]?.intelligenceState)
            assertTrue(manualPin.isEnabled)

            // Restore model in /models -> must recover enabled & retryEligible cleanly
            includeVersatile = true
            repo.discoverModelsForProvider("groq").getOrThrow()
            val restoredBundle = repo.observeProviderBundles().first().first { it.provider.id == "groq" }
            val restoredVersatile = restoredBundle.models.first { it.modelId == "llama-3.3-70b-versatile" }
            assertTrue(restoredVersatile.isEnabled)
            assertTrue(restoredVersatile.retryEligible)
            assertEquals("", restoredVersatile.lastErrorCategory)
        } finally {
            db.close()
        }
    }

    @Test
    fun http403ModelAccessDeniedDoesNotPoisonValidApiKeyAndFallsBackToWorkingSibling() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(
                    AiHttpResponse(
                        200,
                        """{"data":[
                            {"id":"openai/gpt-oss-120b","context_window":131072},
                            {"id":"llama-3.3-70b-versatile","context_window":131072}
                        ]}"""
                    )
                )

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val model = runCatching { JSONObject(jsonBody).optString("model") }.getOrDefault("")
                return when (model) {
                    "openai/gpt-oss-120b" ->
                        Result.success(
                            AiHttpResponse(
                                403,
                                """{"error":{"message":"The model `openai/gpt-oss-120b` does not exist or you do not have access to it.","type":"invalid_request_error","code":"model_not_found"}}"""
                            )
                        )
                    else ->
                        Result.success(
                            AiHttpResponse(
                                200,
                                """{"choices":[{"message":{"content":"Working sibling replied cleanly"}}],"usage":{"prompt_tokens":8,"completion_tokens":5,"total_tokens":13}}"""
                            )
                        )
                }
            }
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()
            repo.addApiKey("groq", "Groq Key", "gsk_403_isolation_12345", autoVerify = true).getOrThrow()
            repo.discoverModelsForProvider("groq").getOrThrow()

            val restricted = db.aiModelDao().findByProviderAndModelId("groq", "openai/gpt-oss-120b")!!
            repo.setDefaultModel(restricted)

            // Routing hits restricted model (403 model_not_found) -> must isolate ONLY that model and fall back to sibling
            val outcome = repo.sendAiPrompt("Hello GYAMA", AiTaskType.GENERAL_CHAT)
            assertTrue(outcome is AiRoutingOutcome.Success)
            val success = outcome as AiRoutingOutcome.Success
            assertEquals("llama-3.3-70b-versatile", success.usedModel.modelId)
            assertTrue(success.failedAttempts.any { it.modelId == "openai/gpt-oss-120b" && it.errorCategory == "MODEL_ACCESS_DENIED" })

            val bundle = repo.observeProviderBundles().first().first { it.provider.id == "groq" }
            assertEquals(ProviderHealthStatus.CONNECTED, bundle.effectiveHealthStatus)
            assertTrue(bundle.keys.all { it.healthStatus != ProviderHealthStatus.INVALID_KEY })
            val restrictedAfter = bundle.models.first { it.modelId == "openai/gpt-oss-120b" }
            assertEquals("MODEL_ACCESS_DENIED", restrictedAfter.lastErrorCategory)
            assertFalse(restrictedAfter.retryEligible)
            val evalRestricted = bundle.modelEvaluations["openai/gpt-oss-120b"]!!
            assertEquals(ModelErrorBucket.MODEL_ACCESS_DENIED, ModelErrorBucketClassifier.classify(restrictedAfter, evalRestricted))
        } finally {
            db.close()
        }
    }

    @Test
    fun developerInstructionNotEnabledAutomaticallyRetriesInlineAndPersistsCompatibility() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)

        var http400Count = 0
        var inlineSuccessCount = 0
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(
                    AiHttpResponse(
                        200,
                        """{"models":[
                            {"name":"models/gemma-3-27b-it","displayName":"Gemma 3 27B","inputTokenLimit":131072,"outputTokenLimit":8192,"supportedGenerationMethods":["generateContent"]}
                        ]}"""
                    )
                )

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val payload = JSONObject(jsonBody)
                return if (payload.has("systemInstruction")) {
                    http400Count++
                    Result.success(
                        AiHttpResponse(
                            400,
                            """{"error":{"code":400,"message":"Developer instruction is not enabled for models/gemma-3-27b-it.","status":"INVALID_ARGUMENT"}}"""
                        )
                    )
                } else {
                    inlineSuccessCount++
                    Result.success(
                        AiHttpResponse(
                            200,
                            """{"candidates":[{"content":{"parts":[{"text":"{\"name\":\"Gemma 3 27B\",\"best_for\":\"general & Marathi\",\"marathi\":true,\"note\":\"Inline system prompt supported\"}"}]}}],"usageMetadata":{"promptTokenCount":12,"candidatesTokenCount":14,"totalTokenCount":26}}"""
                        )
                    )
                }
            }
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()
            repo.addApiKey("google_gemini", "Gemini Key", "AIzaGemmaInlineTest1234", autoVerify = true).getOrThrow()
            repo.discoverModelsForProvider("google_gemini").getOrThrow()

            val gemma = db.aiModelDao().findByProviderAndModelId("google_gemini", "gemma-3-27b-it")!!
            repo.setDefaultModel(gemma)

            // First execution: hits HTTP 400 on systemInstruction -> auto-retries ONCE inline -> succeeds & persists sys=0
            val firstRes = repo.testSingleModel("google_gemini", gemma)
            assertTrue(firstRes.healthResult.inferenceSucceeded)
            assertFalse(firstRes.healthResult.systemInstructionSupported)
            assertEquals(1, http400Count)
            assertEquals(1, inlineSuccessCount)

            val updatedGemma = db.aiModelDao().findByProviderAndModelId("google_gemini", "gemma-3-27b-it")!!
            assertTrue(ModelRegistrationProfileCodec.requiresInlineSystemPrompt(updatedGemma.capabilityTestSummary))
            val decodedProfile = ModelRegistrationProfileCodec.decode(updatedGemma.capabilityTestSummary)
            assertNotNull(decodedProfile)
            assertEquals("Gemma 3 27B", decodedProfile?.selfReportedName)
            assertEquals(true, decodedProfile?.marathiSupported)

            // Second execution through AiRoutingEngine: must directly send inline prompt with ZERO extra HTTP 400 calls
            val secondOutcome = repo.sendAiPrompt("मराठीत उत्तर दे", AiTaskType.MARATHI_ASSISTANCE, preferredProviderId = "google_gemini", preferredModelId = "gemma-3-27b-it")
            assertTrue(secondOutcome is AiRoutingOutcome.Success)
            assertEquals(1, http400Count)
            assertEquals(2, inlineSuccessCount)
        } finally {
            db.close()
        }
    }

    @Test
    fun batchOnboardingRegistrationProbeSeparatesPassModelsAndErrorGroupedFailuresWithSelfReport() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(
                    AiHttpResponse(
                        200,
                        """{"data":[
                            {"id":"llama-3.3-70b-versatile","context_window":131072},
                            {"id":"restricted-pro-model","context_window":131072},
                            {"id":"retired-v1-model","context_window":8192},
                            {"id":"gemma-inline-free","context_window":32768},
                            {"id":"whisper-large-v3"}
                        ]}"""
                    )
                )

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val payload = JSONObject(jsonBody)
                val model = payload.optString("model")
                val hasSystemRole = run {
                    val msgs = payload.optJSONArray("messages")
                    var found = false
                    if (msgs != null) {
                        for (i in 0 until msgs.length()) {
                            if (msgs.optJSONObject(i)?.optString("role") == "system") found = true
                        }
                    }
                    found
                }
                return when (model) {
                    "llama-3.3-70b-versatile" ->
                        Result.success(
                            AiHttpResponse(
                                200,
                                """{"choices":[{"message":{"content":"{\"name\":\"Llama 3.3 70B\",\"best_for\":\"coding & planning\",\"marathi\":true,\"note\":\"Fast free chat\"}"}}],"usage":{"prompt_tokens":14,"completion_tokens":16,"total_tokens":30}}""",
                                headers = mapOf("x-ratelimit-limit-requests" to "30", "x-ratelimit-remaining-requests" to "28")
                            )
                        )
                    "restricted-pro-model" ->
                        Result.success(
                            AiHttpResponse(
                                403,
                                """{"error":{"message":"The model `restricted-pro-model` does not exist or you do not have access to it."}}"""
                            )
                        )
                    "retired-v1-model" ->
                        Result.success(
                            AiHttpResponse(
                                404,
                                """{"error":{"message":"The model `retired-v1-model` has been decommissioned and is no longer supported."}}"""
                            )
                        )
                    "gemma-inline-free" ->
                        if (hasSystemRole) {
                            Result.success(
                                AiHttpResponse(
                                    400,
                                    """{"error":{"message":"Developer instruction is not enabled for this model."}}"""
                                )
                            )
                        } else {
                            Result.success(
                                AiHttpResponse(
                                    200,
                                    """{"choices":[{"message":{"content":"{\"name\":\"Gemma Inline\",\"best_for\":\"quick answers\",\"marathi\":false,\"note\":\"Inline mode\"}"}}],"usage":{"prompt_tokens":10,"completion_tokens":12,"total_tokens":22}}"""
                                )
                            )
                        }
                    else ->
                        Result.success(AiHttpResponse(404, """{"error":{"message":"Model not found"}}"""))
                }
            }
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()

            val observedStages = mutableListOf<OnboardingStage>()
            val result = repo.submitUniversalApiKey(
                rawSecret = "gsk_batch_verify_12345678",
                nickname = "Batch Groq",
                maxFreeProbeCount = 4,
                onProgress = { progress -> observedStages += progress.stage }
            ).getOrThrow()

            assertEquals("groq", result.providerId)
            assertEquals(ProviderHealthStatus.CONNECTED, result.healthCheck.status)
            assertEquals(2, result.passedModelsCount)
            assertEquals(2, result.failedModelsCount)
            assertTrue(observedStages.contains(OnboardingStage.VALIDATING_KEY))
            assertTrue(observedStages.contains(OnboardingStage.DISCOVERING_MODELS))
            assertTrue(observedStages.contains(OnboardingStage.PROBING_FREE_MODELS))
            assertTrue(observedStages.contains(OnboardingStage.COMPLETED))

            val bundle = repo.observeProviderBundles().first().first { it.provider.id == "groq" }
            // Working PASS models contain the 2 verified models, and a PASS model is promoted as default
            val workingIds = bundle.workingModels.map { it.modelId }.toSet()
            assertEquals(setOf("llama-3.3-70b-versatile", "gemma-inline-free"), workingIds)
            assertTrue(bundle.workingModels.any { it.isDefault })

            // Verify decoded registration profile + live quota exposure on llama
            val llama = bundle.workingModels.first { it.modelId == "llama-3.3-70b-versatile" }
            val llamaProfile = ModelRegistrationProfileCodec.decode(llama.capabilityTestSummary)
            assertEquals("Llama 3.3 70B", llamaProfile?.selfReportedName)
            assertEquals("coding & planning", llamaProfile?.bestFor)
            assertEquals(true, llamaProfile?.marathiSupported)
            assertTrue(bundle.modelEvaluations["llama-3.3-70b-versatile"]?.quotaExposed == true)

            // Verify error-grouped rejection buckets separate 403, 404, and non-chat cleanly
            val bucketsByModel = bundle.rejectedModels.associate { m ->
                m.modelId to ModelErrorBucketClassifier.classify(m, bundle.modelEvaluations[m.modelId]!!)
            }
            assertEquals(ModelErrorBucket.MODEL_ACCESS_DENIED, bucketsByModel["restricted-pro-model"])
            assertEquals(ModelErrorBucket.MODEL_RETIRED, bucketsByModel["retired-v1-model"])
            assertEquals(ModelErrorBucket.NON_CHAT, bucketsByModel["whisper-large-v3"])
        } finally {
            db.close()
        }
    }

    @Test
    fun inspectModelDetailsEnforcesZeroCostGuardOnBillableModelsAndCapturesTwoLayerDetails() = runTest {
        val db = buildInMemoryDb()
        val store = PersistentMemorySecretStore()
        val keyManager = ApiKeyManager(store)

        var paidPostCalls = 0
        var freePostCalls = 0
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                when {
                    url.contains("openai.com") ->
                        Result.success(AiHttpResponse(200, """{"data":[{"id":"gpt-4o-mini"}]}"""))
                    else ->
                        Result.success(
                            AiHttpResponse(
                                200,
                                """{"data":[
                                    {"id":"llama-3.3-70b-versatile","context_window":131072},
                                    {"id":"llama-3.1-8b-instant","context_window":131072}
                                ]}"""
                            )
                        )
                }

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                if (url.contains("openai.com")) {
                    paidPostCalls++
                    return Result.success(AiHttpResponse(200, """{"choices":[{"message":{"content":"Paid"}}]}"""))
                }
                freePostCalls++
                return Result.success(
                    AiHttpResponse(
                        200,
                        """{"choices":[{"message":{"content":"{\"name\":\"Llama Instant\",\"best_for\":\"fast replies\",\"marathi\":true,\"note\":\"Low latency\"}"}}],"usage":{"prompt_tokens":9,"completion_tokens":11,"total_tokens":20}}""",
                        headers = mapOf("x-ratelimit-limit-requests" to "60", "x-ratelimit-remaining-requests" to "58")
                    )
                )
            }
        }

        try {
            val repo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            repo.seedBuiltInCatalogIfNeeded()

            // OpenAI billable model: inspectModelDetails MUST refuse without explicit allowBillableExecution=true
            repo.addApiKey("openai", "Paid Key", "sk-proj-guard_test_12345", autoVerify = false).getOrThrow()
            val gpt4oMini = db.aiModelDao().findByProviderAndModelId("openai", "gpt-4o-mini")!!
            val blockedInspect = repo.inspectModelDetails("openai", gpt4oMini, allowBillableExecution = false)
            assertFalse(blockedInspect.healthResult.inferenceSucceeded)
            assertEquals(0, paidPostCalls)

            // Free Groq onboarding with maxFreeProbeCount=1 leaves 1 unchecked free model, then batch verifies remaining
            val onboard = repo.submitUniversalApiKey("gsk_details_guard_12345", "Free Groq", maxFreeProbeCount = 1).getOrThrow()
            assertEquals(1, onboard.passedModelsCount)
            assertEquals(1, onboard.remainingUncheckedFreeCount)
            assertEquals(1, freePostCalls)

            val remainingSummary = repo.verifyFreeModelsBatch("groq", maxCount = 8)
            assertEquals(1, remainingSummary.checkedCount)
            assertEquals(1, remainingSummary.passedCount)
            assertEquals(0, remainingSummary.remainingUncheckedCount)
            assertEquals(2, freePostCalls)

            val instant = db.aiModelDao().findByProviderAndModelId("groq", "llama-3.1-8b-instant")!!
            val detailResult = repo.inspectModelDetails("groq", instant, allowBillableExecution = false)
            assertTrue(detailResult.healthResult.inferenceSucceeded)
            val refreshedInstant = db.aiModelDao().findByProviderAndModelId("groq", "llama-3.1-8b-instant")!!
            val profile = ModelRegistrationProfileCodec.decode(refreshedInstant.capabilityTestSummary)
            assertEquals("Llama Instant", profile?.selfReportedName)
            assertEquals("fast replies", profile?.bestFor)
            assertEquals(true, profile?.marathiSupported)

            val groqBundle = repo.observeProviderBundles().first().first { it.provider.id == "groq" }
            assertEquals(2, groqBundle.workingModels.size)
            assertEquals(0, groqBundle.uncheckedFreeModels.size)
            assertTrue(groqBundle.modelEvaluations["llama-3.1-8b-instant"]?.quotaExposed == true)
        } finally {
            db.close()
        }
    }
}
