package com.gyama.app.core.ai

import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity

data class ProviderSetupGuide(
    val providerId: String,
    val stepsEn: List<String>,
    val stepsMr: List<String>,
    val zeroCostNoteEn: String,
    val zeroCostNoteMr: String
)

data class BuiltInProviderSpec(
    val provider: AiProviderEntity,
    val starterModels: List<AiModelEntity>,
    val setupGuide: ProviderSetupGuide
)

/**
 * Curated catalog of independently maintained built-in AI provider specifications.
 * No API keys or secrets are included. All limits represent documented provider limits
 * (DOCUMENTED_LIMIT), never live account remaining balances.
 */
object BuiltInProviderCatalog {

    const val LAST_VERIFIED_DATE = "2026-12-03"

    val builtInProviders: List<BuiltInProviderSpec> = listOf(
        // 1. Google Gemini (Google AI Studio)
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "google_gemini",
                displayName = "Google Gemini (AI Studio)",
                isBuiltIn = true,
                officialWebsiteUrl = "https://ai.google.dev/",
                officialDocsUrl = "https://ai.google.dev/gemini-api/docs",
                apiKeyPageUrl = "https://aistudio.google.com/apikey",
                baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.GEMINI_COMPATIBLE,
                authType = AuthType.GEMINI_API_KEY_HEADER,
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.FREE_VERIFIED,
                freeQuotaDocs = "Free tier available via Google AI Studio without billing (even for models with published paid pricing). Stops cleanly at quota.",
                rateLimitDocs = "Documented free limits vary by model (typically 10-15 RPM, 250-1500 RPD, 250K-1M TPM).",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 10,
                rpmLimit = 15,
                rpdLimit = 1500,
                tpmLimit = 250_000,
                paidHardCapSupportedByProvider = false
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "google_gemini",
                    modelId = "gemini-2.5-flash",
                    displayName = "Gemini 2.5 Flash",
                    modelFamily = "Gemini 2.5",
                    contextWindow = 1_048_576,
                    maxOutputTokens = 65_536,
                    inputPricePerMillionUsd = 0.15,
                    outputPricePerMillionUsd = 0.60,
                    freeTierEligible = true,
                    supportedEndpoint = "/models/gemini-2.5-flash:generateContent",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    supportsReasoning = true,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Google AI Studio Free Tier eligible (paid pricing applies only when billing is linked)."
                ),
                AiModelEntity(
                    providerId = "google_gemini",
                    modelId = "gemini-2.0-flash",
                    displayName = "Gemini 2.0 Flash",
                    modelFamily = "Gemini 2.0",
                    contextWindow = 1_048_576,
                    maxOutputTokens = 8_192,
                    inputPricePerMillionUsd = 0.10,
                    outputPricePerMillionUsd = 0.40,
                    freeTierEligible = true,
                    supportedEndpoint = "/models/gemini-2.0-flash:generateContent",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Google AI Studio Free Tier eligible."
                ),
                AiModelEntity(
                    providerId = "google_gemini",
                    modelId = "gemini-2.5-flash-lite",
                    displayName = "Gemini 2.5 Flash-Lite",
                    modelFamily = "Gemini 2.5",
                    contextWindow = 1_048_576,
                    maxOutputTokens = 65_536,
                    inputPricePerMillionUsd = 0.075,
                    outputPricePerMillionUsd = 0.30,
                    freeTierEligible = true,
                    supportedEndpoint = "/models/gemini-2.5-flash-lite:generateContent",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Google AI Studio Free Tier eligible."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "google_gemini",
                stepsEn = listOf(
                    "Open https://aistudio.google.com/apikey in your browser and sign in with your Google account.",
                    "Click 'Create API key' and choose a project without billing attached for strict zero-cost usage.",
                    "Copy the generated key and paste it into GYAMA (either Universal Key Bar or Google Gemini).",
                    "GYAMA automatically validates the key via /models and classifies all discovered Gemini/Gemma models."
                ),
                stepsMr = listOf(
                    "ब्राउझरमध्ये https://aistudio.google.com/apikey उघडा आणि Google खात्याने साइन इन करा.",
                    "'Create API key' वर क्लिक करा आणि बिलिंग नसलेला मोफत प्रोजेक्ट निवडा.",
                    "तयार झालेली API Key कॉपी करा आणि GYAMA मध्ये पेस्ट करा.",
                    "GYAMA आपोआप /models द्वारे की तपासून सर्व मॉडेल्स शोधतो व वर्गीकरण करतो."
                ),
                zeroCostNoteEn = "Do NOT link a billing account if you want strict zero-cost protection. Free tier stops cleanly when daily quota is reached.",
                zeroCostNoteMr = "शून्य-खर्च संरक्षणासाठी बिलिंग खाते जोडू नका. मोफत मर्यादा संपल्यावर वापर आपोआप थांबतो."
            )
        ),

        // 2. Groq
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "groq",
                displayName = "Groq Cloud",
                isBuiltIn = true,
                officialWebsiteUrl = "https://groq.com/",
                officialDocsUrl = "https://console.groq.com/docs/overview",
                apiKeyPageUrl = "https://console.groq.com/keys",
                baseUrl = "https://api.groq.com/openai/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.FREE_VERIFIED,
                freeQuotaDocs = "Free developer tier with fast LPU inference and documented RPM/RPD/TPM/TPD caps.",
                rateLimitDocs = "Returns live x-ratelimit-remaining-requests and x-ratelimit-remaining-tokens headers.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 20,
                rpmLimit = 30,
                rpdLimit = 1000,
                tpmLimit = 12_000,
                tpdLimit = 100_000L,
                paidHardCapSupportedByProvider = false
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "groq",
                    modelId = "llama-3.3-70b-versatile",
                    displayName = "Llama 3.3 70B Versatile",
                    modelFamily = "Llama 3.3",
                    contextWindow = 131_072,
                    maxOutputTokens = 32_768,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Groq Free Developer Tier eligible."
                ),
                AiModelEntity(
                    providerId = "groq",
                    modelId = "llama-3.1-8b-instant",
                    displayName = "Llama 3.1 8B Instant",
                    modelFamily = "Llama 3.1",
                    contextWindow = 131_072,
                    maxOutputTokens = 131_072,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Groq Free Developer Tier eligible."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "groq",
                stepsEn = listOf(
                    "Open https://console.groq.com/keys and sign up or sign in (no credit card required for Free plan).",
                    "Click 'Create API Key', enter a name like 'GYAMA Android', and copy the key starting with 'gsk_'.",
                    "Paste the key in GYAMA — it auto-detects Groq Cloud, validates the key, and discovers active models."
                ),
                stepsMr = listOf(
                    "https://console.groq.com/keys उघडा आणि मोफत खाते तयार करा (क्रेडिट कार्ड आवश्यक नाही).",
                    "'Create API Key' वर क्लिक करा आणि 'gsk_' ने सुरू होणारी की कॉपी करा.",
                    "GYAMA मध्ये की पेस्ट करा — Groq Cloud आपोआप ओळखून मॉडेल्स शोधले जातील."
                ),
                zeroCostNoteEn = "Groq's Free Tier does not require a credit card and returns HTTP 429 cleanly when rate limits are reached.",
                zeroCostNoteMr = "Groq मोफत प्लॅनसाठी क्रेडिट कार्ड लागत नाही आणि मर्यादा संपल्यावर HTTP 429 देते."
            )
        ),

        // 3. Cerebras
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "cerebras",
                displayName = "Cerebras Inference",
                isBuiltIn = true,
                officialWebsiteUrl = "https://www.cerebras.ai/",
                officialDocsUrl = "https://inference-docs.cerebras.ai/",
                apiKeyPageUrl = "https://cloud.cerebras.ai/",
                baseUrl = "https://api.cerebras.ai/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.FREE_VERIFIED,
                freeQuotaDocs = "Free API tier with daily token allowance and ultra-fast wafer-scale inference.",
                rateLimitDocs = "Documented Free Tier: ~30 RPM, 14,400 RPD, ~60K TPM, 1M TPD (verify in Cerebras Console).",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 30,
                rpmLimit = 30,
                rpdLimit = 14_400,
                tpmLimit = 60_000,
                tpdLimit = 1_000_000L,
                paidHardCapSupportedByProvider = false
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "cerebras",
                    modelId = "llama-3.3-70b",
                    displayName = "Llama 3.3 70B (Cerebras)",
                    modelFamily = "Llama 3.3",
                    contextWindow = 131_072,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Cerebras Free Tier eligible."
                ),
                AiModelEntity(
                    providerId = "cerebras",
                    modelId = "llama3.1-8b",
                    displayName = "Llama 3.1 8B (Cerebras)",
                    modelFamily = "Llama 3.1",
                    contextWindow = 131_072,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Cerebras Free Tier eligible."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "cerebras",
                stepsEn = listOf(
                    "Visit https://cloud.cerebras.ai/ and create a free developer account.",
                    "Navigate to API Keys and click 'Generate API Key'.",
                    "Paste the 'csk-...' key into GYAMA to automatically verify and discover models."
                ),
                stepsMr = listOf(
                    "https://cloud.cerebras.ai/ ला भेट द्या आणि मोफत डेव्हलपर खाते तयार करा.",
                    "API Keys विभागात जा आणि 'Generate API Key' वर क्लिक करा.",
                    "'csk-...' की GYAMA मध्ये पेस्ट करा — प्रदाता व मॉडेल्स आपोआप तपासले जातील."
                ),
                zeroCostNoteEn = "Verify your account remains on the Free tier on cloud.cerebras.ai with no payment card added.",
                zeroCostNoteMr = "तुमचे खाते मोफत टियरवरच असल्याचे आणि कोणतेही पेमेंट कार्ड जोडलेले नसल्याचे तपासा."
            )
        ),

        // 4. OpenRouter (Free + Credits-Aware)
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "openrouter_free",
                displayName = "OpenRouter",
                isBuiltIn = true,
                officialWebsiteUrl = "https://openrouter.ai/",
                officialDocsUrl = "https://openrouter.ai/docs/quickstart",
                apiKeyPageUrl = "https://openrouter.ai/keys",
                baseUrl = "https://openrouter.ai/api/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                nonSecretHeadersJson = """{"HTTP-Referer":"https://gyama.local","X-Title":"GYAMA Android"}""",
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.FREE_LIMITED,
                freeQuotaDocs = "Models ending with ':free' are usable at $0 cost with daily request limits (20 RPM, 50 RPD without credits, 1000 RPD with >=$10 credits).",
                rateLimitDocs = "Non-':free' models require account credits or explicit paid approval; /auth/key exposes live key limit/usage.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 40,
                rpmLimit = 20,
                rpdLimit = 50,
                paidHardCapSupportedByProvider = true
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "openrouter_free",
                    modelId = "google/gemini-2.0-flash-exp:free",
                    displayName = "Gemini 2.0 Flash Exp (:free)",
                    modelFamily = "Gemini 2.0",
                    contextWindow = 1_048_576,
                    inputPricePerMillionUsd = 0.0,
                    outputPricePerMillionUsd = 0.0,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "OpenRouter :free model ($0)."
                ),
                AiModelEntity(
                    providerId = "openrouter_free",
                    modelId = "meta-llama/llama-3.3-70b-instruct:free",
                    displayName = "Llama 3.3 70B Instruct (:free)",
                    modelFamily = "Llama 3.3",
                    contextWindow = 131_072,
                    inputPricePerMillionUsd = 0.0,
                    outputPricePerMillionUsd = 0.0,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "OpenRouter :free model ($0)."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "openrouter_free",
                stepsEn = listOf(
                    "Open https://openrouter.ai/keys and sign in.",
                    "Create a key (optionally set a credit limit on OpenRouter itself) and copy the 'sk-or-...' key.",
                    "Paste it in GYAMA — GYAMA queries /auth/key for credit balance and /models for pricing & ':free' models."
                ),
                stepsMr = listOf(
                    "https://openrouter.ai/keys उघडा आणि साइन इन करा.",
                    "नवीन की तयार करा आणि 'sk-or-...' की कॉपी करा.",
                    "GYAMA मध्ये पेस्ट करा — क्रेडिट शिल्लक व ':free' तसेच सशुल्क मॉडेल्सची किंमत आपोआप तपासली जाईल."
                ),
                zeroCostNoteEn = "With $0 balance, OpenRouter only permits ':free' models and never bills you. Non-':free' models stay blocked unless credits or explicit approval exist.",
                zeroCostNoteMr = "$0 बॅलन्स असताना OpenRouter फक्त ':free' मॉडेल्स चालवते आणि कोणतेही शुल्क आकारत नाही."
            )
        ),

        // 5. Mistral AI (Experiment Free Tier)
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "mistral_free",
                displayName = "Mistral AI (Free Tier)",
                isBuiltIn = true,
                officialWebsiteUrl = "https://mistral.ai/",
                officialDocsUrl = "https://docs.mistral.ai/",
                apiKeyPageUrl = "https://console.mistral.ai/api-keys/",
                baseUrl = "https://api.mistral.ai/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.FREE_LIMITED,
                freeQuotaDocs = "Mistral Experiment plan provides free API access with rate limits (1 RPS, ~500K TPM, 1B tokens/month).",
                rateLimitDocs = "Rate-limited per second/minute and monthly token caps under the Experiment tier.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 50,
                rpmLimit = 60,
                tpmLimit = 500_000,
                monthlyTokenLimit = 1_000_000_000L,
                paidHardCapSupportedByProvider = false
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "mistral_free",
                    modelId = "mistral-small-latest",
                    displayName = "Mistral Small Latest",
                    modelFamily = "Mistral Small",
                    contextWindow = 32_768,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Mistral Experiment free tier eligible."
                ),
                AiModelEntity(
                    providerId = "mistral_free",
                    modelId = "open-mistral-nemo",
                    displayName = "Open Mistral Nemo",
                    modelFamily = "Mistral Nemo",
                    contextWindow = 128_000,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Mistral Experiment free tier eligible."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "mistral_free",
                stepsEn = listOf(
                    "Open https://console.mistral.ai/api-keys/ and choose the free Experiment plan (no card required).",
                    "Create a new API key and copy it immediately.",
                    "Paste it into Mistral AI in GYAMA and tap 'Test Connection' / 'Refresh Models'."
                ),
                stepsMr = listOf(
                    "https://console.mistral.ai/api-keys/ उघडा आणि मोफत Experiment प्लॅन निवडा (कार्ड आवश्यक नाही).",
                    "नवीन API Key तयार करा आणि कॉपी करा.",
                    "GYAMA मध्ये Mistral AI अंतर्गत की जोडा आणि कनेक्शन तपासा."
                ),
                zeroCostNoteEn = "Select only the free Experiment plan; do not upgrade to Scale or enter billing info.",
                zeroCostNoteMr = "फक्त मोफत Experiment प्लॅन निवडा; बिलिंग माहिती जोडू नका."
            )
        ),

        // 6. GitHub Models (Free Tier)
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "github_models",
                displayName = "GitHub Models (Free Tier)",
                isBuiltIn = true,
                officialWebsiteUrl = "https://github.com/marketplace/models",
                officialDocsUrl = "https://docs.github.com/en/github-models",
                apiKeyPageUrl = "https://github.com/settings/tokens",
                baseUrl = "https://models.inference.ai.azure.com",
                modelsEndpoint = "",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                supportsModelDiscovery = false,
                freeTierStatus = FreeTierStatus.FREE_LIMITED,
                freeQuotaDocs = "Free prototyping tier with GitHub Personal Access Token (models:read scope) and daily request caps.",
                rateLimitDocs = "Documented Low tier: ~15 RPM / 150 RPD; High tier: ~10 RPM / 50 RPD.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 60,
                rpmLimit = 15,
                rpdLimit = 150,
                paidHardCapSupportedByProvider = false
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "github_models",
                    modelId = "gpt-4o-mini",
                    displayName = "GPT-4o Mini (GitHub Models)",
                    modelFamily = "GPT-4o",
                    contextWindow = 128_000,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "GitHub Models free prototyping tier eligible."
                ),
                AiModelEntity(
                    providerId = "github_models",
                    modelId = "Llama-3.3-70B-Instruct",
                    displayName = "Llama 3.3 70B Instruct (GitHub)",
                    modelFamily = "Llama 3.3",
                    contextWindow = 128_000,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "GitHub Models free prototyping tier eligible."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "github_models",
                stepsEn = listOf(
                    "Open https://github.com/settings/tokens and create a Fine-Grained Personal Access Token.",
                    "Grant ONLY the 'Models: Read' permission (minimum privilege).",
                    "Paste the token in GYAMA — GitHub Models uses curated starter/manual model IDs."
                ),
                stepsMr = listOf(
                    "https://github.com/settings/tokens उघडा आणि Fine-Grained Personal Access Token तयार करा.",
                    "फक्त 'Models: Read' परवानगी द्या.",
                    "टोकन GYAMA मध्ये पेस्ट करा."
                ),
                zeroCostNoteEn = "GitHub Models free prototyping tier stops cleanly when daily rate limits are reached.",
                zeroCostNoteMr = "GitHub Models चा मोफत टियर मर्यादा संपल्यावर आपोआप थांबतो; कोणतेही शुल्क आकारले जात नाही."
            )
        ),

        // 7. NVIDIA NIM (Free Developer Credits)
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "nvidia_nim",
                displayName = "NVIDIA NIM",
                isBuiltIn = true,
                officialWebsiteUrl = "https://build.nvidia.com/",
                officialDocsUrl = "https://docs.api.nvidia.com/nim/",
                apiKeyPageUrl = "https://build.nvidia.com/",
                baseUrl = "https://integrate.api.nvidia.com/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.FREE_LIMITED,
                freeQuotaDocs = "Free NVIDIA Developer Program API credits for prototyping (typically 1000-5000 credits, ~40 RPM).",
                rateLimitDocs = "Documented ~40 RPM on NVIDIA Build free prototyping credits.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = false,
                priorityOrder = 70,
                rpmLimit = 40,
                paidHardCapSupportedByProvider = false
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "nvidia_nim",
                    modelId = "meta/llama-3.3-70b-instruct",
                    displayName = "Llama 3.3 70B Instruct (NVIDIA NIM)",
                    modelFamily = "Llama 3.3",
                    contextWindow = 131_072,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "NVIDIA Build free developer credits eligible."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "nvidia_nim",
                stepsEn = listOf(
                    "Sign in to https://build.nvidia.com/ with a free NVIDIA Developer account.",
                    "Generate an API key starting with 'nvapi-'.",
                    "Paste the key into GYAMA to auto-detect NVIDIA NIM and discover available models."
                ),
                stepsMr = listOf(
                    "https://build.nvidia.com/ वर मोफत NVIDIA डेव्हलपर खात्याने साइन इन करा.",
                    "'nvapi-' ने सुरू होणारी API Key तयार करा.",
                    "GYAMA मध्ये की पेस्ट करा आणि मॉडेल्स शोधा."
                ),
                zeroCostNoteEn = "Free developer prototyping credits stop once exhausted unless you subscribe to NVIDIA AI Enterprise.",
                zeroCostNoteMr = "मोफत डेव्हलपर क्रेडिट्स संपल्यावर शुल्क आकारले जात नाही."
            )
        ),

        // 8. SambaNova Cloud
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "sambanova",
                displayName = "SambaNova Cloud",
                isBuiltIn = true,
                officialWebsiteUrl = "https://cloud.sambanova.ai/",
                officialDocsUrl = "https://docs.sambanova.ai/",
                apiKeyPageUrl = "https://cloud.sambanova.ai/apis",
                baseUrl = "https://api.sambanova.ai/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.FREE_LIMITED,
                freeQuotaDocs = "Free developer tier with fast RDU inference and documented RPM/RPD caps.",
                rateLimitDocs = "Documented free tier rate limits vary by model (typically 20-30 RPM).",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = false,
                priorityOrder = 80,
                rpmLimit = 20,
                paidHardCapSupportedByProvider = false
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "sambanova",
                    modelId = "Meta-Llama-3.3-70B-Instruct",
                    displayName = "Llama 3.3 70B Instruct (SambaNova)",
                    modelFamily = "Llama 3.3",
                    contextWindow = 131_072,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "SambaNova free developer tier eligible."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "sambanova",
                stepsEn = listOf(
                    "Open https://cloud.sambanova.ai/apis and sign in.",
                    "Create a free API key and paste it into GYAMA."
                ),
                stepsMr = listOf(
                    "https://cloud.sambanova.ai/apis उघडा आणि साइन इन करा.",
                    "मोफत API Key तयार करून GYAMA मध्ये पेस्ट करा."
                ),
                zeroCostNoteEn = "Free developer tier enforces RPM/RPD caps without billing.",
                zeroCostNoteMr = "मोफत डेव्हलपर टियरवर कोणतेही बिलिंग लागत नाही."
            )
        ),

        // 9. Hugging Face Inference
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "huggingface",
                displayName = "Hugging Face Inference",
                isBuiltIn = true,
                officialWebsiteUrl = "https://huggingface.co/",
                officialDocsUrl = "https://huggingface.co/docs/inference-providers/index",
                apiKeyPageUrl = "https://huggingface.co/settings/tokens",
                baseUrl = "https://router.huggingface.co/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.FREE_LIMITED,
                freeQuotaDocs = "Free tier includes monthly inference credits ($0.10/mo free, $2/mo on HF PRO).",
                rateLimitDocs = "Monthly credit allowance; stops when free credits are exhausted.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = false,
                priorityOrder = 90,
                paidHardCapSupportedByProvider = false
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "huggingface",
                    modelId = "meta-llama/Llama-3.3-70B-Instruct",
                    displayName = "Llama 3.3 70B Instruct (HF)",
                    modelFamily = "Llama 3.3",
                    contextWindow = 131_072,
                    freeTierEligible = true,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.READY_FREE_QUOTA,
                    statusReason = "Hugging Face monthly free inference allowance."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "huggingface",
                stepsEn = listOf(
                    "Open https://huggingface.co/settings/tokens and create a Fine-Grained token with 'Inference Providers' permission.",
                    "Paste the 'hf_...' token in GYAMA."
                ),
                stepsMr = listOf(
                    "https://huggingface.co/settings/tokens वर 'Inference Providers' परवानगीसह 'hf_...' टोकन तयार करा.",
                    "GYAMA मध्ये टोकन पेस्ट करा."
                ),
                zeroCostNoteEn = "Free HF accounts receive limited monthly inference credits; PRO users can register their HF PRO subscription.",
                zeroCostNoteMr = "मोफत HF खात्यावर मर्यादित मासिक मोफत क्रेडिट मिळते."
            )
        ),

        // 10. OpenAI (Paid by default unless user registers prepaid credits / promo)
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "openai",
                displayName = "OpenAI",
                isBuiltIn = true,
                officialWebsiteUrl = "https://platform.openai.com/",
                officialDocsUrl = "https://platform.openai.com/docs/overview",
                apiKeyPageUrl = "https://platform.openai.com/api-keys",
                baseUrl = "https://api.openai.com/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.PAID_ONLY,
                freeQuotaDocs = "OpenAI API is pay-as-you-go (Note: ChatGPT Plus/Pro website subscription does NOT cover OpenAI API usage).",
                rateLimitDocs = "Usage Tier RPM/TPM depends on your OpenAI organization tier; returned in x-ratelimit-* headers.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = false,
                priorityOrder = 100,
                paidHardCapSupportedByProvider = true
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "openai",
                    modelId = "gpt-4o-mini",
                    displayName = "GPT-4o Mini",
                    modelFamily = "GPT-4o",
                    contextWindow = 128_000,
                    maxOutputTokens = 16_384,
                    inputPricePerMillionUsd = 0.15,
                    outputPricePerMillionUsd = 0.60,
                    freeTierEligible = false,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = false,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED,
                    statusReason = "Billable OpenAI API model; requires prepaid credits or explicit paid approval."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "openai",
                stepsEn = listOf(
                    "Open https://platform.openai.com/api-keys and create an API key (sk-proj-...).",
                    "Configure monthly budget limits in OpenAI Billing settings.",
                    "In GYAMA, register prepaid credits or explicitly enable paid usage with a spending cap if desired."
                ),
                stepsMr = listOf(
                    "https://platform.openai.com/api-keys वरून API Key (sk-proj-...) तयार करा.",
                    "OpenAI Billing मध्ये मासिक मर्यादा सेट करा.",
                    "GYAMA मध्ये प्रीपेड क्रेडिट्स नोंदवा किंवा स्पष्ट खर्चाची मर्यादा ठेवून सशुल्क वापर मंजूर करा."
                ),
                zeroCostNoteEn = "ChatGPT website subscriptions NEVER pay for OpenAI API calls. GYAMA keeps OpenAI models blocked until credits or explicit paid authorization exist.",
                zeroCostNoteMr = "ChatGPT वेबसाइट सबस्क्रिप्शन OpenAI API साठी लागू नसते. स्पष्ट मंजुरीशिवाय वापर अवरोधित राहतो."
            )
        ),

        // 11. Anthropic Claude
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "anthropic",
                displayName = "Anthropic Claude",
                isBuiltIn = true,
                officialWebsiteUrl = "https://www.anthropic.com/",
                officialDocsUrl = "https://docs.anthropic.com/",
                apiKeyPageUrl = "https://console.anthropic.com/settings/keys",
                baseUrl = "https://api.anthropic.com/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.ANTHROPIC_COMPATIBLE,
                authType = AuthType.CUSTOM_HEADER,
                customAuthHeaderName = "x-api-key",
                nonSecretHeadersJson = """{"anthropic-version":"2023-06-01"}""",
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.PAID_ONLY,
                freeQuotaDocs = "Anthropic Console API uses prepaid credits (Claude Pro/Max web plans do NOT cover API usage).",
                rateLimitDocs = "Returns anthropic-ratelimit-requests-* and anthropic-ratelimit-tokens-* headers.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = false,
                priorityOrder = 110,
                paidHardCapSupportedByProvider = true
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "anthropic",
                    modelId = "claude-3-5-haiku-latest",
                    displayName = "Claude 3.5 Haiku",
                    modelFamily = "Claude 3.5",
                    contextWindow = 200_000,
                    maxOutputTokens = 8_192,
                    inputPricePerMillionUsd = 0.80,
                    outputPricePerMillionUsd = 4.00,
                    freeTierEligible = false,
                    supportedEndpoint = "/messages",
                    supportsJsonMode = false,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = false,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED,
                    statusReason = "Billable Anthropic API model; requires prepaid credits or explicit paid approval."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "anthropic",
                stepsEn = listOf(
                    "Open https://console.anthropic.com/settings/keys and generate a key starting with 'sk-ant-'.",
                    "Paste the key into GYAMA to automatically configure Anthropic x-api-key auth and discover models."
                ),
                stepsMr = listOf(
                    "https://console.anthropic.com/settings/keys वर 'sk-ant-' की तयार करा.",
                    "GYAMA मध्ये की पेस्ट करा — मॉडेल्स आपोआप शोधली जातील."
                ),
                zeroCostNoteEn = "Claude web subscriptions do not pay for API calls. Register prepaid credits or explicit spending cap before executing.",
                zeroCostNoteMr = "Claude वेब सबस्क्रिप्शन API साठी लागू नसते. वापरण्यापूर्वी क्रेडिट्स किंवा खर्च मर्यादा सेट करा."
            )
        ),

        // 12. DeepSeek
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "deepseek",
                displayName = "DeepSeek",
                isBuiltIn = true,
                officialWebsiteUrl = "https://www.deepseek.com/",
                officialDocsUrl = "https://api-docs.deepseek.com/",
                apiKeyPageUrl = "https://platform.deepseek.com/api_keys",
                baseUrl = "https://api.deepseek.com/v1",
                modelsEndpoint = "/models",
                apiFormat = ApiFormat.OPENAI_COMPATIBLE,
                authType = AuthType.BEARER_TOKEN,
                supportsModelDiscovery = true,
                freeTierStatus = FreeTierStatus.PAID_ONLY,
                freeQuotaDocs = "DeepSeek API uses prepaid balance (new accounts may receive promotional credits).",
                rateLimitDocs = "No strict RPM cap; subject to dynamic server concurrency.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = false,
                priorityOrder = 120,
                paidHardCapSupportedByProvider = false
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "deepseek",
                    modelId = "deepseek-chat",
                    displayName = "DeepSeek Chat",
                    modelFamily = "DeepSeek V3",
                    contextWindow = 65_536,
                    maxOutputTokens = 8_192,
                    inputPricePerMillionUsd = 0.27,
                    outputPricePerMillionUsd = 1.10,
                    freeTierEligible = false,
                    supportedEndpoint = "/chat/completions",
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = false,
                    isEnabled = true,
                    isDefault = true,
                    availabilityStatus = ModelAvailabilityStatus.PAID_APPROVAL_REQUIRED,
                    statusReason = "Billable DeepSeek API model unless promotional credits are registered."
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "deepseek",
                stepsEn = listOf(
                    "Open https://platform.deepseek.com/api_keys and create a key.",
                    "Paste it in GYAMA and register promotional/prepaid credits if applicable."
                ),
                stepsMr = listOf(
                    "https://platform.deepseek.com/api_keys वर की तयार करा.",
                    "GYAMA मध्ये पेस्ट करा आणि असल्यास प्रमोशनल क्रेडिट्स नोंदवा."
                ),
                zeroCostNoteEn = "DeepSeek requires prepaid credits after any signup promo expires.",
                zeroCostNoteMr = "प्रमोशनल क्रेडिट्सनंतर प्रीपेड बॅलन्स आवश्यक आहे."
            )
        )
    )

    fun getSpec(providerId: String): BuiltInProviderSpec? =
        builtInProviders.firstOrNull { it.provider.id == providerId }

    fun getGuide(providerId: String): ProviderSetupGuide? =
        getSpec(providerId)?.setupGuide

    fun defaultCustomGuide(): ProviderSetupGuide = ProviderSetupGuide(
        providerId = "custom",
        stepsEn = listOf(
            "Verify the provider offers an official HTTPS endpoint (OpenAI-compatible, Gemini-compatible, or Anthropic-compatible).",
            "Generate an API key on the provider's official dashboard.",
            "Enter the HTTPS Base URL, select the protocol, and enter at least one Model ID.",
            "Add your API key (encrypted locally on device) and tap 'Test Connection' / 'Refresh Models'."
        ),
        stepsMr = listOf(
            "प्रदात्याचा अधिकृत HTTPS एंडपॉइंट (OpenAI, Gemini किंवा Anthropic सुसंगत) असल्याचे तपासा.",
            "प्रदात्याच्या अधिकृत डॅशबोर्डवर API Key तयार करा.",
            "HTTPS Base URL, प्रोटोकॉल आणि किमान एक Model ID प्रविष्ट करा.",
            "तुमची API Key जोडा (डिव्हाइसवर एन्क्रिप्टेड) आणि 'कनेक्शन तपासा' वर टॅप करा."
        ),
        zeroCostNoteEn = "Custom providers start in UNKNOWN / CHECKING status. Register a free plan, subscription, credits, or explicit paid spending cap to enable routing.",
        zeroCostNoteMr = "कस्टम प्रदाते सुरुवातीला UNKNOWN / CHECKING स्थितीत असतात. राउटिंगसाठी मोफत प्लॅन, सबस्क्रिप्शन, क्रेडिट्स किंवा खर्च मर्यादा जोडा."
    )
}
