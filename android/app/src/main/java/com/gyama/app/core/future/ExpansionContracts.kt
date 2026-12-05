package com.gyama.app.core.future

/**
 * Clean architectural contracts for future GYAMA expansion.
 * IMPORTANT: In Version 1.0, NO external AI providers, backends, or paid services
 * are connected. Every implementation in v1.0 honestly reports NOT_CONNECTED.
 */
enum class ModuleConnectionState {
    CONNECTED,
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
 * Honest Version 1.0 offline stub registry (kept for legacy contract verification).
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

/**
 * Live autonomous company module registry derived strictly from real AI provider
 * readiness and local factory engine capabilities.
 */
object LiveCompanyAgentCatalog {
    fun resolveModules(hasReadyAiProvider: Boolean): List<ExpansionModuleInfo> {
        val aiState = if (hasReadyAiProvider) ModuleConnectionState.CONNECTED else ModuleConnectionState.NOT_CONNECTED
        return listOf(
            ExpansionModuleInfo(
                id = "executive_ai",
                nameEn = "Executive AI Orchestrator",
                nameMr = "कार्यकारी AI प्रमुख (Executive AI)",
                roleEn = "Drives the 17-stage lifecycle, dependency delegation, and zero-cost enforcement.",
                roleMr = "१७-टप्प्यांची प्रक्रिया, एजंट समन्वय आणि शून्य-खर्च धोरण नियंत्रित करतो.",
                state = aiState,
                requiresExternalService = true
            ),
            ExpansionModuleInfo(
                id = "product_agent",
                nameEn = "Product & Docs Agent",
                nameMr = "उत्पादन व दस्तऐवज एजंट",
                roleEn = "Parses requirements, defines file blueprints, and writes README/User Guide/Reports.",
                roleMr = "आवश्यकता विश्लेषण, ब्ल्यूप्रिंट आणि दस्तऐवज तयार करतो.",
                state = aiState,
                requiresExternalService = true
            ),
            ExpansionModuleInfo(
                id = "research_agent",
                nameEn = "Research & Knowledge Agent",
                nameMr = "संशोधन व ज्ञानभांडार एजंट",
                roleEn = "Queries local OperationalKnowledge to reuse verified fixes and avoid failed approaches.",
                roleMr = "जुने यशस्वी उपाय व टाळावयाच्या त्रुटी स्थानिक डेटाबेसमधून तपासतो.",
                state = ModuleConnectionState.LOCAL_ONLY,
                requiresExternalService = false
            ),
            ExpansionModuleInfo(
                id = "planning_agent",
                nameEn = "Planning Agent",
                nameMr = "नियोजन एजंट",
                roleEn = "Generates structured milestone tasks directly inside Room SQLite.",
                roleMr = "Room डेटाबेसमध्ये प्रोजेक्ट कार्यांची यादी तयार करतो.",
                state = ModuleConnectionState.LOCAL_ONLY,
                requiresExternalService = false
            ),
            ExpansionModuleInfo(
                id = "frontend_agent",
                nameEn = "Frontend Engineering Agent",
                nameMr = "फ्रंटएंड एजंट (HTML/CSS/UI)",
                roleEn = "Builds responsive UI files and repairs frontend/DOM diagnostics.",
                roleMr = "UI फाईल्स आणि DOM जोडणी तयार व दुरुस्त करतो.",
                state = aiState,
                requiresExternalService = true
            ),
            ExpansionModuleInfo(
                id = "backend_agent",
                nameEn = "Backend / Logic Agent",
                nameMr = "बॅकएंड / लॉजिक एजंट",
                roleEn = "Implements validation, CRUD handlers, error handling, and build verification.",
                roleMr = "बिझनेस लॉजिक, इनपुट पडताळणी आणि बिल्ड तपासणी करतो.",
                state = aiState,
                requiresExternalService = true
            ),
            ExpansionModuleInfo(
                id = "database_agent",
                nameEn = "Database & Storage Agent",
                nameMr = "डेटाबेस व स्टोरेज एजंट",
                roleEn = "Creates local persistence layer and writes sandboxed workspace files.",
                roleMr = "लोकल स्टोरेज लेयर आणि सुरक्षित फाईल्स जतन करतो.",
                state = aiState,
                requiresExternalService = true
            ),
            ExpansionModuleInfo(
                id = "qa_agent",
                nameEn = "QA Build, Test & Retest Agent",
                nameMr = "गुणवत्ता व चाचणी एजंट (QA)",
                roleEn = "Executes real disk-backed HTML/CSS/JS syntax, DOM, CRUD, and retest verification.",
                roleMr = "प्रत्यक्ष फाईल्सवर बिल्ड, चाचण्या व पुनःचाचणी चालवतो.",
                state = ModuleConnectionState.LOCAL_ONLY,
                requiresExternalService = false
            ),
            ExpansionModuleInfo(
                id = "security_agent",
                nameEn = "Security & ZIP Delivery Agent",
                nameMr = "सुरक्षा व ZIP वितरण एजंट",
                roleEn = "Scans for secret leaks, XSS, unsafe eval, path traversal, and builds verified ZIP packages.",
                roleMr = "गोपनीय की, XSS धोके तपासून सुरक्षित ZIP पॅकेज तयार करतो.",
                state = ModuleConnectionState.LOCAL_ONLY,
                requiresExternalService = false
            ),
            ExpansionModuleInfo(
                id = "ui_ux_designer_agent",
                nameEn = "UI / UX Designer Agent",
                nameMr = "UI / UX डिझायनर एजंट",
                roleEn = "Defines visual layout, accessible contrast, and control interaction contracts.",
                roleMr = "सुंदर UI मांडणी, रंगसंगती व सुलभ वापरकर्ता अनुभव नियोजन करतो.",
                state = aiState,
                requiresExternalService = true
            ),
            ExpansionModuleInfo(
                id = "devops_ci_agent",
                nameEn = "DevOps / CI Build Agent",
                nameMr = "DevOps / CI बिल्ड एजंट",
                roleEn = "Runs local Gradle APK builds or delegates cloud CI builds to GitHub Actions.",
                roleMr = "लोकल Gradle किंवा GitHub Actions द्वारे APK बिल्ड चालवतो.",
                state = ModuleConnectionState.LOCAL_ONLY,
                requiresExternalService = false
            ),
            ExpansionModuleInfo(
                id = "release_deploy_agent",
                nameEn = "Release & Deploy Agent",
                nameMr = "रिलीझ व डिप्लॉय एजंट",
                roleEn = "Exports verified ZIP deliverables, SHA-256 checksums, and deployment targets.",
                roleMr = "पडताळलेले ZIP पॅकेज आणि डिप्लॉयमेंट टार्गेट नोंदवतो.",
                state = ModuleConnectionState.LOCAL_ONLY,
                requiresExternalService = false
            ),
            ExpansionModuleInfo(
                id = "lifecycle_maintenance_agent",
                nameEn = "Lifecycle Maintenance Agent",
                nameMr = "देखभाल व अद्ययावत एजंट",
                roleEn = "Persists Project Memory snapshots and verifies delivered product health over time.",
                roleMr = "प्रोजेक्ट स्मृती जतन करून वितरणानंतरची आरोग्य तपासणी करतो.",
                state = ModuleConnectionState.LOCAL_ONLY,
                requiresExternalService = false
            ),
            ExpansionModuleInfo(
                id = "compliance_finance_agent",
                nameEn = "Compliance & Cost Policy Agent",
                nameMr = "अनुपालन व शून्य-खर्च धोरण एजंट",
                roleEn = "Enforces strict zero-unauthorized-billing across AI models and free infrastructure.",
                roleMr = "AI मॉडेल्स व मोफत संसाधनांमध्ये शून्य-अनधिकृत खर्च धोरण लागू करतो.",
                state = ModuleConnectionState.LOCAL_ONLY,
                requiresExternalService = false
            ),
            ExpansionModuleInfo(
                id = "self_audit_agent",
                nameEn = "Self-Audit & Optimization Agent",
                nameMr = "स्व-ऑडिट व सुधारणा एजंट",
                roleEn = "Analyzes persisted factory runs to compute completion rates and failure prevention rules.",
                roleMr = "पूर्ण झालेल्या रन्सचे विश्लेषण करून गुणवत्ता व यशाचा दर मोजतो.",
                state = ModuleConnectionState.LOCAL_ONLY,
                requiresExternalService = false
            )
        )
    }
}
