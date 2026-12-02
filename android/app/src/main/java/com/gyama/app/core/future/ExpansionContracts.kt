package com.gyama.app.core.future

/**
 * Clean architectural contracts for future GYAMA expansion.
 * IMPORTANT: In Version 1.0, NO external AI providers, backends, or paid services
 * are connected. Every implementation in v1.0 honestly reports NOT_CONNECTED.
 */
enum class ModuleConnectionState {
    LOCAL_ONLY,
    NOT_CONNECTED
}

data class ExpansionModuleInfo(
    val id: String,
    val nameEn: String,
    val nameMr: String,
    val roleEn: String,
    val roleMr: String,
    val state: ModuleConnectionState,
    val requiresExternalService: Boolean
)

interface AiProviderClient {
    val providerId: String
    val state: ModuleConnectionState
    suspend fun sendPrompt(prompt: String): Result<String>
}

interface AiModelRouter {
    val state: ModuleConnectionState
    fun selectAvailableProvider(): AiProviderClient?
}

interface AiAgentOrchestrator {
    val state: ModuleConnectionState
    fun listPlannedAgents(): List<ExpansionModuleInfo>
}

interface RequirementAnalyzer { val state: ModuleConnectionState }
interface ProjectPlanner { val state: ModuleConnectionState }
interface CodingEngine { val state: ModuleConnectionState }
interface BuildAndTestEngine { val state: ModuleConnectionState }
interface DebuggingRecoveryEngine { val state: ModuleConnectionState }
interface FreeResourceDiscovery { val state: ModuleConnectionState }
interface QuotaTimeManager { val state: ModuleConnectionState }
interface KnowledgeBaseEngine { val state: ModuleConnectionState }
interface FinalProductDelivery { val state: ModuleConnectionState }

/**
 * Honest Version 1.0 offline stub registry.
 * Never fabricates AI responses, agent runs, or quota metrics.
 */
class OfflineExpansionRegistry :
    AiModelRouter,
    AiAgentOrchestrator,
    RequirementAnalyzer,
    ProjectPlanner,
    CodingEngine,
    BuildAndTestEngine,
    DebuggingRecoveryEngine,
    FreeResourceDiscovery,
    QuotaTimeManager,
    KnowledgeBaseEngine,
    FinalProductDelivery {

    override val state: ModuleConnectionState = ModuleConnectionState.NOT_CONNECTED

    override fun selectAvailableProvider(): AiProviderClient? = null

    override fun listPlannedAgents(): List<ExpansionModuleInfo> = listOf(
        ExpansionModuleInfo(
            id = "req_analyzer",
            nameEn = "Requirement Analyzer",
            nameMr = "आवश्यकता विश्लेषक (Requirement Analyzer)",
            roleEn = "Parses founder briefs into structured technical specs once connected.",
            roleMr = "कनेक्ट झाल्यावर प्रोजेक्ट आवश्यकतांचे तांत्रिक आराखड्यात रूपांतर करतो.",
            state = ModuleConnectionState.NOT_CONNECTED,
            requiresExternalService = true
        ),
        ExpansionModuleInfo(
            id = "project_planner",
            nameEn = "Project Planner",
            nameMr = "प्रोजेक्ट नियोजक (Project Planner)",
            roleEn = "Generates phased milestones and task trees from approved specs.",
            roleMr = "मंजूर आवश्यकतांवरून टप्पे आणि कार्यांची यादी तयार करतो.",
            state = ModuleConnectionState.NOT_CONNECTED,
            requiresExternalService = true
        ),
        ExpansionModuleInfo(
            id = "coding_engine",
            nameEn = "Coding Engine",
            nameMr = "कोडिंग इंजिन (Coding Engine)",
            roleEn = "Generates source code modules via configured free AI providers.",
            roleMr = "जोडलेल्या मोफत AI प्रदात्याद्वारे सोर्स कोड तयार करतो.",
            state = ModuleConnectionState.NOT_CONNECTED,
            requiresExternalService = true
        ),
        ExpansionModuleInfo(
            id = "build_test_engine",
            nameEn = "Build & Testing Engine",
            nameMr = "बिल्ड आणि चाचणी इंजिन (Build & Test)",
            roleEn = "Runs automated compilation and test suites via connected CI runners.",
            roleMr = "कनेक्ट केलेल्या CI सर्व्हरद्वारे बिल्ड आणि चाचण्या चालवतो.",
            state = ModuleConnectionState.NOT_CONNECTED,
            requiresExternalService = true
        ),
        ExpansionModuleInfo(
            id = "debug_recovery",
            nameEn = "Debugging & Error Recovery",
            nameMr = "त्रुटी निवारण (Debugging & Recovery)",
            roleEn = "Inspects compiler errors and proposes verified fixes.",
            roleMr = "त्रुटी तपासून योग्य सुधारणा सुचवतो.",
            state = ModuleConnectionState.NOT_CONNECTED,
            requiresExternalService = true
        ),
        ExpansionModuleInfo(
            id = "resource_discovery",
            nameEn = "Free Resource Discovery",
            nameMr = "मोफत संसाधन शोध (Resource Discovery)",
            roleEn = "Verifies open-source & zero-cost tier availability.",
            roleMr = "मोफत आणि ओपन-सोर्स साधनांची उपलब्धता तपासतो.",
            state = ModuleConnectionState.NOT_CONNECTED,
            requiresExternalService = true
        ),
        ExpansionModuleInfo(
            id = "knowledge_base",
            nameEn = "Self-Learning & Knowledge Base",
            nameMr = "ज्ञानभांडार (Knowledge Base)",
            roleEn = "Stores verified reusable patterns locally for future builds.",
            roleMr = "भविष्यातील प्रोजेक्ट्ससाठी उपयुक्त माहिती सुरक्षित ठेवतो.",
            state = ModuleConnectionState.LOCAL_ONLY,
            requiresExternalService = false
        ),
        ExpansionModuleInfo(
            id = "final_delivery",
            nameEn = "Final Product Delivery",
            nameMr = "अंतिम वितरण (Final Delivery)",
            roleEn = "Packages signed release artifacts and deployment guides.",
            roleMr = "तयार APK व वितरण मार्गदर्शिका एकत्रित करतो.",
            state = ModuleConnectionState.NOT_CONNECTED,
            requiresExternalService = true
        )
    )
}
