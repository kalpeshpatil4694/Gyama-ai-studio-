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
 * Curated catalog of independently maintained built-in free-tier AI provider specifications.
 * No API keys or secrets are included. All free-tier metadata reflects official documentation
 * as of the last verified date and should be checked on each provider's official portal.
 */
object BuiltInProviderCatalog {

    const val LAST_VERIFIED_DATE = "2026-04-01"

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
                freeQuotaDocs = "Free tier available via Google AI Studio without billing (subject to RPM/RPD limits per model).",
                rateLimitDocs = "Per-minute and daily request/token quotas vary by Gemini model. Check Google AI Studio quota docs.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 10
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "google_gemini",
                    modelId = "gemini-2.5-flash",
                    displayName = "Gemini 2.5 Flash",
                    contextWindow = 1_048_576,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true
                ),
                AiModelEntity(
                    providerId = "google_gemini",
                    modelId = "gemini-2.0-flash",
                    displayName = "Gemini 2.0 Flash",
                    contextWindow = 1_048_576,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false
                ),
                AiModelEntity(
                    providerId = "google_gemini",
                    modelId = "gemini-2.5-flash-lite",
                    displayName = "Gemini 2.5 Flash-Lite",
                    contextWindow = 1_048_576,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "google_gemini",
                stepsEn = listOf(
                    "Open https://aistudio.google.com/apikey in your browser and sign in with your Google account.",
                    "Click 'Create API key' and choose a project without billing attached for strict zero-cost usage.",
                    "Copy the generated key and return to GYAMA Settings -> AI Providers -> Google Gemini.",
                    "Tap 'Add API Key', give it a nickname (e.g. 'Personal Free'), paste the key, and save.",
                    "Tap 'Test Connection' and 'Discover Models' to verify live connectivity."
                ),
                stepsMr = listOf(
                    "ब्राउझरमध्ये https://aistudio.google.com/apikey उघडा आणि तुमच्या Google खात्याने साइन इन करा.",
                    "'Create API key' वर क्लिक करा आणि बिलिंग नसलेला मोफत प्रोजेक्ट निवडा.",
                    "तयार झालेली API Key कॉपी करा आणि GYAMA Settings -> AI Providers -> Google Gemini मध्ये या.",
                    "'API Key जोडा' वर टॅप करा, नाव द्या (उदा. 'मोफत की'), की पेस्ट करा आणि जतन करा.",
                    "'कनेक्शन तपासा' आणि 'मॉडेल्स शोधा' वापरून कनेक्शन खात्री करा."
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
                freeQuotaDocs = "Free developer tier with fast LPU inference and daily/per-minute request & token caps.",
                rateLimitDocs = "Returns live x-ratelimit-remaining-requests and x-ratelimit-remaining-tokens headers.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 20
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "groq",
                    modelId = "llama-3.3-70b-versatile",
                    displayName = "Llama 3.3 70B Versatile",
                    contextWindow = 131_072,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true
                ),
                AiModelEntity(
                    providerId = "groq",
                    modelId = "llama-3.1-8b-instant",
                    displayName = "Llama 3.1 8B Instant",
                    contextWindow = 131_072,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "groq",
                stepsEn = listOf(
                    "Open https://console.groq.com/keys and sign up or sign in (no credit card required for Free plan).",
                    "Click 'Create API Key', enter a name like 'GYAMA Android', and copy the key starting with 'gsk_'.",
                    "In GYAMA Settings -> AI Providers -> Groq Cloud, tap 'Add API Key' and paste it.",
                    "Tap 'Test Connection' or 'Discover Models' to pull currently active free Groq models."
                ),
                stepsMr = listOf(
                    "https://console.groq.com/keys उघडा आणि मोफत खाते तयार करा किंवा साइन इन करा (क्रेडिट कार्ड आवश्यक नाही).",
                    "'Create API Key' वर क्लिक करा, 'GYAMA Android' नाव द्या आणि 'gsk_' ने सुरू होणारी की कॉपी करा.",
                    "GYAMA Settings -> AI Providers -> Groq Cloud मध्ये 'API Key जोडा' वर टॅप करून पेस्ट करा.",
                    "'कनेक्शन तपासा' किंवा 'मॉडेल्स शोधा' वापरून चालू मोफत मॉडेल्स तपासा."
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
                rateLimitDocs = "Per-minute and daily token/request limits published in Cerebras Inference Docs.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 30
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "cerebras",
                    modelId = "llama-3.3-70b",
                    displayName = "Llama 3.3 70B (Cerebras)",
                    contextWindow = 131_072,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true
                ),
                AiModelEntity(
                    providerId = "cerebras",
                    modelId = "llama3.1-8b",
                    displayName = "Llama 3.1 8B (Cerebras)",
                    contextWindow = 131_072,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "cerebras",
                stepsEn = listOf(
                    "Visit https://cloud.cerebras.ai/ and create a free developer account.",
                    "Navigate to the API Keys section and click 'Generate API Key'.",
                    "Copy the API key and add it under GYAMA -> AI Providers -> Cerebras Inference.",
                    "Run 'Test Connection' and 'Discover Models' to verify active endpoints."
                ),
                stepsMr = listOf(
                    "https://cloud.cerebras.ai/ ला भेट द्या आणि मोफत डेव्हलपर खाते तयार करा.",
                    "API Keys विभागात जा आणि 'Generate API Key' वर क्लिक करा.",
                    "की कॉपी करा आणि GYAMA -> AI Providers -> Cerebras Inference मध्ये जोडा.",
                    "'कनेक्शन तपासा' आणि 'मॉडेल्स शोधा' वापरून कनेक्शन खात्री करा."
                ),
                zeroCostNoteEn = "Verify your account remains on the Free tier on cloud.cerebras.ai with no payment card added.",
                zeroCostNoteMr = "तुमचे खाते मोफत टियरवरच असल्याचे आणि कोणतेही पेमेंट कार्ड जोडलेले नसल्याचे तपासा."
            )
        ),

        // 4. OpenRouter (Free Models)
        BuiltInProviderSpec(
            provider = AiProviderEntity(
                id = "openrouter_free",
                displayName = "OpenRouter (Free Models)",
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
                freeQuotaDocs = "Models ending with ':free' are usable at $0 cost with daily request limits (no credits needed).",
                rateLimitDocs = "Free models have per-minute and daily limits; avoid non-':free' model IDs on funded accounts.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = true,
                priorityOrder = 40
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "openrouter_free",
                    modelId = "google/gemini-2.0-flash-exp:free",
                    displayName = "Gemini 2.0 Flash Exp (:free)",
                    contextWindow = 1_048_576,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true
                ),
                AiModelEntity(
                    providerId = "openrouter_free",
                    modelId = "meta-llama/llama-3.3-70b-instruct:free",
                    displayName = "Llama 3.3 70B Instruct (:free)",
                    contextWindow = 131_072,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "openrouter_free",
                stepsEn = listOf(
                    "Open https://openrouter.ai/keys and sign in without adding any payment credits.",
                    "Click 'Create Key', name it 'GYAMA', and copy the key starting with 'sk-or-'.",
                    "Paste the key into GYAMA -> AI Providers -> OpenRouter (Free Models).",
                    "Use only models ending in ':free' so requests remain strictly zero-cost."
                ),
                stepsMr = listOf(
                    "https://openrouter.ai/keys उघडा आणि कोणतेही पेमेंट क्रेडिट न जोडता साइन इन करा.",
                    "'Create Key' वर क्लिक करा, 'GYAMA' नाव द्या आणि 'sk-or-' की कॉपी करा.",
                    "ही की GYAMA -> AI Providers -> OpenRouter (Free Models) मध्ये पेस्ट करा.",
                    "शून्य-खर्चासाठी फक्त ':free' ने संपणारी मॉडेल्स निवडा."
                ),
                zeroCostNoteEn = "With $0 balance, OpenRouter only permits ':free' models and never bills you.",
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
                freeQuotaDocs = "Mistral Experiment plan provides free API access with phone verification and rate limits.",
                rateLimitDocs = "Rate-limited per second/minute and monthly token caps under the Experiment tier.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = false,
                priorityOrder = 50
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "mistral_free",
                    modelId = "mistral-small-latest",
                    displayName = "Mistral Small Latest",
                    contextWindow = 32_768,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true
                ),
                AiModelEntity(
                    providerId = "mistral_free",
                    modelId = "open-mistral-nemo",
                    displayName = "Open Mistral Nemo",
                    contextWindow = 128_000,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "mistral_free",
                stepsEn = listOf(
                    "Open https://console.mistral.ai/api-keys/ and choose the free Experiment plan (no card required).",
                    "Create a new API key and copy it immediately.",
                    "Enable Mistral AI in GYAMA, paste the API key, and tap 'Test Connection'."
                ),
                stepsMr = listOf(
                    "https://console.mistral.ai/api-keys/ उघडा आणि मोफत Experiment प्लॅन निवडा (कार्ड आवश्यक नाही).",
                    "नवीन API Key तयार करा आणि तात्काळ कॉपी करा.",
                    "GYAMA मध्ये Mistral AI सुरू करा, की पेस्ट करा आणि 'कनेक्शन तपासा' वर टॅप करा."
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
                rateLimitDocs = "Rate-limited per minute and per day depending on model tier; manual model ID entry supported.",
                lastVerifiedDate = LAST_VERIFIED_DATE,
                isEnabled = false,
                priorityOrder = 60
            ),
            starterModels = listOf(
                AiModelEntity(
                    providerId = "github_models",
                    modelId = "gpt-4o-mini",
                    displayName = "GPT-4o Mini (GitHub Models)",
                    contextWindow = 128_000,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = true
                ),
                AiModelEntity(
                    providerId = "github_models",
                    modelId = "Llama-3.3-70B-Instruct",
                    displayName = "Llama 3.3 70B Instruct (GitHub)",
                    contextWindow = 128_000,
                    supportsJsonMode = true,
                    supportsVision = false,
                    supportsTools = false,
                    supportsStreaming = false,
                    isFreeVerified = true,
                    isEnabled = true,
                    isDefault = false
                )
            ),
            setupGuide = ProviderSetupGuide(
                providerId = "github_models",
                stepsEn = listOf(
                    "Open https://github.com/settings/tokens and create a Fine-Grained Personal Access Token.",
                    "Grant ONLY the 'Models: Read' permission (minimum privilege, no repository write access needed).",
                    "Copy the token and add it under GYAMA -> AI Providers -> GitHub Models.",
                    "Because GitHub Models does not expose an automatic /models list here, add or pick model IDs manually."
                ),
                stepsMr = listOf(
                    "https://github.com/settings/tokens उघडा आणि Fine-Grained Personal Access Token तयार करा.",
                    "फक्त 'Models: Read' परवानगी द्या (कमीत कमी परवानगी, रिपॉझिटरी बदलण्याची गरज नाही).",
                    "टोकन कॉपी करा आणि GYAMA -> AI Providers -> GitHub Models मध्ये जोडा.",
                    "मॉडेल IDs मॅन्युअली निवडा किंवा जोडा आणि 'कनेक्शन तपासा' वर क्लिक करा."
                ),
                zeroCostNoteEn = "GitHub Models free prototyping tier stops cleanly when daily rate limits are reached.",
                zeroCostNoteMr = "GitHub Models चा मोफत टियर मर्यादा संपल्यावर आपोआप थांबतो; कोणतेही शुल्क आकारले जात नाही."
            )
        )
    )

    fun getGuide(providerId: String): ProviderSetupGuide? =
        builtInProviders.firstOrNull { it.provider.id == providerId }?.setupGuide

    fun defaultCustomGuide(): ProviderSetupGuide = ProviderSetupGuide(
        providerId = "custom",
        stepsEn = listOf(
            "Verify the provider offers an official HTTPS endpoint (OpenAI-compatible or Gemini-compatible).",
            "Generate a free-tier API key on the provider's official dashboard without enabling paid billing.",
            "Enter the HTTPS Base URL, select the protocol, and enter at least one valid Model ID.",
            "Add your API key (encrypted locally on device) and tap 'Test Connection'."
        ),
        stepsMr = listOf(
            "प्रदात्याचा अधिकृत HTTPS एंडपॉइंट (OpenAI-compatible किंवा Gemini-compatible) असल्याचे तपासा.",
            "प्रदात्याच्या अधिकृत डॅशबोर्डवर बिलिंगशिवाय मोफत API Key तयार करा.",
            "HTTPS Base URL, प्रोटोकॉल आणि किमान एक वैध Model ID प्रविष्ट करा.",
            "तुमची API Key जोडा (डिव्हाइसवर एन्क्रिप्टेड) आणि 'कनेक्शन तपासा' वर टॅप करा."
        ),
        zeroCostNoteEn = "Custom providers start with UNKNOWN cost status. Confirm free-tier limits before enabling.",
        zeroCostNoteMr = "कस्टम प्रदात्यांची किंमत स्थिती UNKNOWN असते. सुरू करण्यापूर्वी मोफत मर्यादा खात्री करा."
    )
}
