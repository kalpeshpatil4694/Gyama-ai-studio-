package com.gyama.app

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.work.BackoffPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.AiHttpResponse
import com.gyama.app.core.ai.ProviderAdapterRegistry
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.factory.AgentExecutionStatus
import com.gyama.app.core.factory.AndroidNativeBuildResult
import com.gyama.app.core.factory.AndroidNativeBuildRunner
import com.gyama.app.core.factory.AndroidProjectScaffolder
import com.gyama.app.core.factory.AndroidToolchainStatus
import com.gyama.app.core.factory.ApkVerificationReport
import com.gyama.app.core.factory.ApkVerifier
import com.gyama.app.core.factory.FactoryAgentRole
import com.gyama.app.core.factory.FactoryDeliveryStageStatus
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.FactoryRunStore
import com.gyama.app.core.factory.FactoryStage
import com.gyama.app.core.factory.FactoryWorkspaceManager
import com.gyama.app.core.factory.FeatureRequirementExtractor
import com.gyama.app.core.factory.GradleBuildReport
import com.gyama.app.core.factory.LocalAndroidNativeBuildRunner
import com.gyama.app.core.factory.PortableWebBuildAndTestEngine
import com.gyama.app.core.factory.StageStatus
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.future.OfflineExpansionRegistry
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.SecretKeyStore
import com.gyama.app.core.security.SecurePrefs
import com.gyama.app.core.security.SecureStorageUnavailableException
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.FounderApprovalStatus
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.repository.AiProviderRepository
import com.gyama.app.data.repository.GyamaRepository
import com.gyama.app.data.repository.ProductFactoryRepository
import com.gyama.app.data.repository.SettingsRepository
import com.gyama.app.ui.viewmodel.GyamaViewModel
import com.gyama.app.worker.AutonomousFactoryWorker
import com.gyama.app.worker.FactoryWorkScheduler
import com.gyama.app.worker.WorkManagerFactoryWorkScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executor
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FactoryAcceptanceAndBackgroundTest {

    private lateinit var context: Context
    private lateinit var tempRoot: File
    private val exportedFilesToClean = mutableListOf<File>()
    private val testDispatcher = StandardTestDispatcher()

    private class MemorySecretStore : SecretKeyStore {
        val map = mutableMapOf<String, String>()
        override fun isAvailable(): Boolean = true
        override fun putSecret(keyId: String, secret: String) { map[keyId] = secret }
        override fun getSecret(keyId: String): String? = map[keyId]
        override fun removeSecret(keyId: String) { map.remove(keyId) }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        tempRoot = File(context.filesDir, "factory_accept_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        exportedFilesToClean.forEach { runCatching { it.delete() } }
        exportedFilesToClean.clear()
        tempRoot.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun buildInMemoryDb(): GyamaDatabase {
        val direct = Executor(Runnable::run)
        return Room.inMemoryDatabaseBuilder(context, GyamaDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(direct)
            .setTransactionExecutor(direct)
            .build()
    }

    private suspend fun setupVerifiedFreeGroq(repo: AiProviderRepository) {
        repo.seedBuiltInCatalogIfNeeded()
        repo.addApiKey("groq", "Test Groq Key", "gsk_accept_test_12345678", autoVerify = false).getOrThrow()
        repo.discoverModelsForProvider("groq").getOrThrow()
    }

    private fun aiTextResponse(text: String, tokens: Int = 35): AiHttpResponse {
        val body = JSONObject().apply {
            put("choices", JSONArray().put(
                JSONObject().put("message", JSONObject().put("content", text))
            ))
            put("usage", JSONObject()
                .put("prompt_tokens", 12)
                .put("completion_tokens", (tokens - 12).coerceAtLeast(1))
                .put("total_tokens", tokens)
            )
        }.toString()
        return AiHttpResponse(200, body)
    }

    private fun extractUserPrompt(jsonBody: String): String {
        val msgs = JSONObject(jsonBody).getJSONArray("messages")
        for (i in msgs.length() - 1 downTo 0) {
            val msg = msgs.getJSONObject(i)
            if (msg.optString("role") == "user") {
                return msg.getString("content")
            }
        }
        return msgs.getJSONObject(0).getString("content")
    }

    private data class WebBundleSpec(
        val title: String,
        val inputMarkup: String,
        val storagePrefix: String,
        val appJs: String,
        val testCasesJson: String,
        val runTestsAssertJs: String
    )

    private fun buildBundlePayload(spec: WebBundleSpec): Map<String, String> {
        val indexHtml = """
            <!DOCTYPE html>
            <html lang="en">
            <head>
              <meta charset="UTF-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
              <title>${spec.title}</title>
              <link rel="stylesheet" href="styles.css" />
            </head>
            <body>
              <main class="container">
                <h1>${spec.title}</h1>
                <p id="errorBanner" class="error hidden"></p>
                ${spec.inputMarkup}
                <div id="outputBox"></div>
                <ul id="itemsList"></ul>
              </main>
              <script src="storage.js"></script>
              <script src="app.js"></script>
            </body>
            </html>
        """.trimIndent()

        val stylesCss = """
            body { font-family: system-ui, sans-serif; background: #0d1117; color: #f0f6fc; margin: 0; padding: 24px; }
            .container { max-width: 720px; margin: 0 auto; background: #161b22; padding: 20px; border-radius: 12px; }
            .error { color: #ff7b72; font-size: 14px; }
            .hidden { display: none; }
        """.trimIndent()

        val storageJs = """
            const STORAGE_KEY = '${spec.storagePrefix}_v1';
            function loadRecords() {
              try {
                const raw = localStorage.getItem(STORAGE_KEY);
                return raw ? JSON.parse(raw) : [];
              } catch (e) {
                return [];
              }
            }
            function saveRecords(items) {
              localStorage.setItem(STORAGE_KEY, JSON.stringify(items));
            }
        """.trimIndent()

        val testsJson = """
            {
              "testCases": ${spec.testCasesJson}
            }
        """.trimIndent()

        val runTestsHtml = """
            <!DOCTYPE html>
            <html lang="en">
            <head><meta charset="UTF-8" /><title>${spec.title} Tests</title></head>
            <body>
              <pre id="results"></pre>
              <script src="../storage.js"></script>
              <script>
                function assert(cond, msg) { if (!cond) throw new Error(msg); }
                assert(typeof loadRecords === 'function', 'loadRecords exists');
                ${spec.runTestsAssertJs}
                document.getElementById('results').textContent = 'PASS';
              </script>
            </body>
            </html>
        """.trimIndent()

        return mapOf(
            "index.html" to indexHtml,
            "styles.css" to stylesCss,
            "storage.js" to storageJs,
            "app.js" to spec.appJs,
            "tests/tests.json" to testsJson,
            "tests/run_tests.html" to runTestsHtml
        )
    }

    private fun createDomainMockHttp(bundle: Map<String, String>, onRepair: ((String) -> String)? = null): AiHttpClient =
        object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("Autonomous Bug-Fixing Engineer") && onRepair != null -> {
                        val repairedApp = onRepair(prompt)
                        Result.success(aiTextResponse("===FILE: app.js===\n$repairedApp\n===END_FILE===", tokens = 50))
                    }
                    prompt.contains("Frontend Specialist Team") -> {
                        val payload = """
                            ===FILE: index.html===
                            ${bundle["index.html"]}
                            ===END_FILE===
                            ===FILE: styles.css===
                            ${bundle["styles.css"]}
                            ===END_FILE===
                        """.trimIndent()
                        Result.success(aiTextResponse(payload, tokens = 60))
                    }
                    prompt.contains("Database & Persistence Specialist Team") -> {
                        val payload = """
                            ===FILE: storage.js===
                            ${bundle["storage.js"]}
                            ===END_FILE===
                        """.trimIndent()
                        Result.success(aiTextResponse(payload, tokens = 40))
                    }
                    prompt.contains("Backend & Domain Logic Specialist Team") -> {
                        val payload = """
                            ===FILE: app.js===
                            ${bundle["app.js"]}
                            ===END_FILE===
                        """.trimIndent()
                        Result.success(aiTextResponse(payload, tokens = 70))
                    }
                    prompt.contains("QA & Test Engineering Team") -> {
                        val payload = """
                            ===FILE: tests/tests.json===
                            ${bundle["tests/tests.json"]}
                            ===END_FILE===
                            ===FILE: tests/run_tests.html===
                            ${bundle["tests/run_tests.html"]}
                            ===END_FILE===
                        """.trimIndent()
                        Result.success(aiTextResponse(payload, tokens = 45))
                    }
                    prompt.contains("Technical Architect") ->
                        Result.success(aiTextResponse("DOM IDs: mainForm, primaryInput, actionBtn, outputBox, itemsList, errorBanner.", tokens = 30))
                    else ->
                        Result.success(aiTextResponse("Validated functional requirements and edge cases.", tokens = 25))
                }
            }
        }

    // -------------------------------------------------------------------------
    // 1. Semantic Non-CRUD & Plural CRUD Feature Extraction / Validation Tests
    // -------------------------------------------------------------------------

    @Test
    fun pluralCrudDetectionAndNonCrudSemanticExtractionWorkWithoutBrittleNameWords() {
        assertTrue(FeatureRequirementExtractor.isCrudProject("MyWork", "Manage daily tasks", "Add and delete items"))
        assertTrue(FeatureRequirementExtractor.isCrudProject("Daily", "Track todos", "Create and complete"))
        assertTrue(FeatureRequirementExtractor.isCrudProject("Ops", "Team checklists", "Edit and remove"))
        assertTrue(FeatureRequirementExtractor.isCrudProject("Board", "Kanban workflow", "Move cards"))

        assertFalse(FeatureRequirementExtractor.isCrudProject("ExpenseMaster", "Personal finance", "Add and edit expenses"))
        assertFalse(FeatureRequirementExtractor.isCrudProject("QuickMemo", "Markdown notes", "Add, edit, and search notes"))

        val converterKw = FeatureRequirementExtractor.extractFeatureKeywords(
            projectName = "XylarionPro",
            description = "A sleek offline companion for daily productivity",
            requirements = "Convert meters to feet and celsius to fahrenheit"
        )
        assertTrue(converterKw.contains("domain:converter"))
        assertFalse(converterKw.any { it in setOf("xylarionpro", "sleek", "companion", "daily", "productivity") })

        val calcKw = FeatureRequirementExtractor.extractFeatureKeywords(
            projectName = "OmniPulse",
            description = "Modern lightweight utility",
            requirements = "Calculate body mass index (BMI) from height and weight"
        )
        assertTrue(calcKw.contains("domain:calculator"))
        assertTrue(calcKw.contains("bmi"))
        assertFalse(calcKw.any { it in setOf("omnipulse", "modern", "lightweight", "utility") })

        val customKw = FeatureRequirementExtractor.extractFeatureKeywords(
            projectName = "Zorblax V9",
            description = "Sleek helpful offline utility",
            requirements = "Generate strong random passwords and copy to clipboard"
        )
        assertTrue(customKw.contains("password"))
        assertTrue(customKw.contains("clipboard"))
        assertFalse(customKw.any { it in setOf("zorblax", "sleek", "helpful", "offline", "utility") })

        val adverbHeavyKw = FeatureRequirementExtractor.extractFeatureKeywords(
            projectName = "ChronoLoom",
            description = "Bespoke polished aesthetic experience",
            requirements = "Smoothly, effortlessly, and reliably synthesize acoustic waveforms with ChronoLoom"
        )
        assertTrue(adverbHeavyKw.contains("synthesize"))
        assertTrue(adverbHeavyKw.contains("acoustic"))
        assertTrue(adverbHeavyKw.contains("waveforms"))
        assertFalse(adverbHeavyKw.any {
            it in setOf("chronoloom", "chrono", "loom", "bespoke", "polished", "smoothly", "effortlessly", "reliably")
        })
    }

    @Test
    fun t7ValidatesNonCrudDomainsStrictlyAndSupportsGenericSoftwareTypes() {
        val wsManager = FactoryWorkspaceManager(File(tempRoot, "t7_ws"))
        val engine = PortableWebBuildAndTestEngine(wsManager)

        // 1) Budget app using "expense" & "income" & "balance" (without literal "budget") -> PASS
        val budgetBundle = buildBundlePayload(
            WebBundleSpec(
                title = "Expense Ledger",
                inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"number\" /><button id=\"actionBtn\" type=\"submit\">Record Expense</button></form>",
                storagePrefix = "budget_ledger",
                appJs = """
                    function escapeHtml(t) { return String(t).replace(/</g, '&lt;'); }
                    function showError(m) { document.getElementById('errorBanner').textContent = m; }
                    let entries = loadRecords();
                    function calculateBalance(items) {
                      return items.reduce((acc, it) => acc + it.amount, 0);
                    }
                    function renderDashboard() {
                      const total = calculateBalance(entries);
                      document.getElementById('outputBox').textContent = 'Balance: ' + total.toFixed(2);
                      document.getElementById('itemsList').innerHTML = entries.map(e => '<li>' + escapeHtml(e.amount) + '</li>').join('');
                    }
                    document.getElementById('mainForm').addEventListener('submit', function(e) {
                      e.preventDefault();
                      const val = parseFloat(document.getElementById('primaryInput').value);
                      if (isNaN(val) || !Number.isFinite(val)) { showError('Invalid amount'); return; }
                      entries.push({ amount: val });
                      saveRecords(entries);
                      renderDashboard();
                    });
                    renderDashboard();
                """.trimIndent(),
                testCasesJson = """[{"id":"1","name":"a"},{"id":"2","name":"b"},{"id":"3","name":"c"}]""",
                runTestsAssertJs = "assert(typeof saveRecords === 'function', 'saveRecords');"
            )
        )
        val budgetWs = wsManager.workspaceDirForProject(501L, "WealthPulse")
        budgetBundle.forEach { (p, c) -> wsManager.writeWorkspaceFile(budgetWs, p, c).getOrThrow() }

        val budgetFeatures = FeatureRequirementExtractor.extractFeatureKeywords(
            "WealthPulse",
            "Personal finance tracker",
            "Track daily expenses and income with edit support"
        )
        val budgetReport = engine.runAutomatedTests(budgetWs, budgetFeatures, "WealthPulse Track daily expenses and income")
        assertTrue("Expected budget suite to pass: ${budgetReport.cases.filter { !it.passed }}", budgetReport.passed)

        // 2) Strict negative check: if expectedFeatures requires timer + history, budget app MUST FAIL T7
        val timerFeatures = FeatureRequirementExtractor.extractFeatureKeywords(
            "FocusPulse",
            "Pomodoro productivity app",
            "Countdown timer with session history"
        )
        val mismatchedReport = engine.runAutomatedTests(budgetWs, timerFeatures, "FocusPulse Countdown timer with session history")
        assertFalse(mismatchedReport.passed)
        assertFalse(mismatchedReport.cases.first { it.testId == "T7_FEATURE_REQUIREMENTS_MATCH" }.passed)

        // 3) Timer, Notes, Quiz, Dashboard semantic validation checks
        val timerWs = wsManager.workspaceDirForProject(502L, "FocusClock")
        buildBundlePayload(
            WebBundleSpec(
                title = "Focus Clock",
                inputMarkup = "<input id=\"primaryInput\" type=\"number\" value=\"25\" /><button id=\"actionBtn\" type=\"button\">Start</button>",
                storagePrefix = "timer_app",
                appJs = """
                    function showError(m) { document.getElementById('errorBanner').textContent = m; }
                    let remainingSeconds = 1500;
                    function formatSeconds(sec) { return Math.floor(sec / 60) + ':' + (sec % 60); }
                    function startCountdown() {
                      const mins = parseInt(document.getElementById('primaryInput').value, 10);
                      if (isNaN(mins) || mins <= 0) { showError('Enter positive minutes'); return; }
                      remainingSeconds = mins * 60;
                      document.getElementById('outputBox').textContent = formatSeconds(remainingSeconds);
                      const history = loadRecords();
                      history.push({ mins });
                      saveRecords(history);
                    }
                    document.getElementById('actionBtn').addEventListener('click', startCountdown);
                """.trimIndent(),
                testCasesJson = """[{"id":"1","name":"t1"},{"id":"2","name":"t2"},{"id":"3","name":"t3"}]""",
                runTestsAssertJs = "assert(typeof saveRecords === 'function', 'save');"
            )
        ).forEach { (p, c) -> wsManager.writeWorkspaceFile(timerWs, p, c).getOrThrow() }
        val timerReport = engine.runAutomatedTests(timerWs, timerFeatures, "Pomodoro countdown timer")
        assertTrue("Expected timer suite to pass: ${timerReport.cases.filter { !it.passed }}", timerReport.passed)

        val notesWs = wsManager.workspaceDirForProject(503L, "InkVault")
        buildBundlePayload(
            WebBundleSpec(
                title = "InkVault Notes",
                inputMarkup = "<form id=\"mainForm\"><textarea id=\"primaryInput\"></textarea><button id=\"actionBtn\" type=\"submit\">Save Note</button></form>",
                storagePrefix = "notes_vault",
                appJs = """
                    function escapeHtml(t) { return String(t).replace(/</g, '&lt;'); }
                    function showError(m) { document.getElementById('errorBanner').textContent = m; }
                    let notes = loadRecords();
                    function renderNotes() {
                      document.getElementById('itemsList').innerHTML = notes.map(n => '<li>' + escapeHtml(n.body) + '</li>').join('');
                      document.getElementById('outputBox').textContent = String(notes.length);
                    }
                    document.getElementById('mainForm').addEventListener('submit', function(e) {
                      e.preventDefault();
                      const body = document.getElementById('primaryInput').value.trim();
                      if (body.length === 0) { showError('Note cannot be empty'); return; }
                      notes.push({ body });
                      saveRecords(notes);
                      renderNotes();
                    });
                    renderNotes();
                """.trimIndent(),
                testCasesJson = """[{"id":"1","name":"n1"},{"id":"2","name":"n2"},{"id":"3","name":"n3"}]""",
                runTestsAssertJs = "assert(typeof loadRecords === 'function', 'load');"
            )
        ).forEach { (p, c) -> wsManager.writeWorkspaceFile(notesWs, p, c).getOrThrow() }
        val notesFeatures = FeatureRequirementExtractor.extractFeatureKeywords("InkVault", "Personal notes", "Create, edit, and save notes")
        val notesReport = engine.runAutomatedTests(notesWs, notesFeatures, "InkVault Personal notes")
        assertTrue("Expected notes suite to pass: ${notesReport.cases.filter { !it.passed }}", notesReport.passed)

        val quizWs = wsManager.workspaceDirForProject(504L, "BrainSpark")
        buildBundlePayload(
            WebBundleSpec(
                title = "BrainSpark Quiz",
                inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"text\" /><button id=\"actionBtn\" type=\"submit\">Check Answer</button></form>",
                storagePrefix = "quiz_scores",
                appJs = """
                    function showError(m) { document.getElementById('errorBanner').textContent = m; }
                    let score = 0;
                    function evaluateAnswer(ans) { return ans.toLowerCase() === 'paris'; }
                    function updateScoreDisplay() {
                      document.getElementById('outputBox').textContent = 'Score: ' + score;
                    }
                    document.getElementById('mainForm').addEventListener('submit', function(e) {
                      e.preventDefault();
                      const ans = document.getElementById('primaryInput').value.trim();
                      if (!ans) { showError('Enter an answer'); return; }
                      if (evaluateAnswer(ans)) score++;
                      saveRecords([{ score }]);
                      updateScoreDisplay();
                    });
                    updateScoreDisplay();
                """.trimIndent(),
                testCasesJson = """[{"id":"1","name":"q1"},{"id":"2","name":"q2"},{"id":"3","name":"q3"}]""",
                runTestsAssertJs = "assert(typeof loadRecords === 'function', 'load');"
            )
        ).forEach { (p, c) -> wsManager.writeWorkspaceFile(quizWs, p, c).getOrThrow() }
        val quizFeatures = FeatureRequirementExtractor.extractFeatureKeywords("BrainSpark", "Interactive trivia", "Quiz questions and score tracking")
        val quizReport = engine.runAutomatedTests(quizWs, quizFeatures, "Interactive quiz questions and score")
        assertTrue("Expected quiz suite to pass: ${quizReport.cases.filter { !it.passed }}", quizReport.passed)
    }

    // -------------------------------------------------------------------------
    // 2. Background Execution, WorkManager Scheduling, Interruption & Recovery
    // -------------------------------------------------------------------------

    @Test
    fun workManagerSchedulingPreventsDuplicatesCancelsCleanlyAndSurvivesViewModelRecreation() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val calcBundle = buildBundlePayload(
            WebBundleSpec(
                title = "Background Calc",
                inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"number\" /><button id=\"actionBtn\" type=\"submit\">Calculate</button></form>",
                storagePrefix = "bg_calc",
                appJs = """
                    function showError(m) { document.getElementById('errorBanner').textContent = m; }
                    function computeSquare(n) { return n * n; }
                    function renderResult(val) { document.getElementById('outputBox').textContent = 'Result: ' + val; }
                    document.getElementById('mainForm').addEventListener('submit', function(e) {
                      e.preventDefault();
                      const n = parseFloat(document.getElementById('primaryInput').value);
                      if (isNaN(n)) { showError('Invalid number'); return; }
                      const out = computeSquare(n);
                      saveRecords([{ n, out }]);
                      renderResult(out);
                    });
                """.trimIndent(),
                testCasesJson = """[{"id":"1","name":"c1"},{"id":"2","name":"c2"},{"id":"3","name":"c3"}]""",
                runTestsAssertJs = "assert(typeof saveRecords === 'function', 'save');"
            )
        )
        val mockHttp = createDomainMockHttp(calcBundle)
        val enqueuedEvents = mutableListOf<Triple<Long, TargetRuntimePlatform, Boolean>>()
        val cancelledProjects = mutableListOf<Long>()
        val recordingScheduler = object : FactoryWorkScheduler {
            override fun enqueueFactoryRun(
                projectId: Long,
                targetPlatform: TargetRuntimePlatform,
                resume: Boolean,
                initialDelayMillis: Long,
                requireFounderApproval: Boolean
            ) {
                enqueuedEvents += Triple(projectId, targetPlatform, requireFounderApproval)
            }

            override fun cancelFactoryRun(projectId: Long) {
                cancelledProjects += projectId
            }
        }

        try {
            // Verify real WorkManagerFactoryWorkScheduler builds connected, exponential-backoff OneTimeWorkRequest
            val realScheduler = WorkManagerFactoryWorkScheduler(context)
            val builtRequest = realScheduler.buildWorkRequest(
                projectId = 99L,
                targetPlatform = TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION,
                resume = true
            )
            assertEquals(AutonomousFactoryWorker::class.java.name, builtRequest.workSpec.workerClassName)
            assertEquals(NetworkType.CONNECTED, builtRequest.workSpec.constraints.requiredNetworkType)
            assertEquals(BackoffPolicy.EXPONENTIAL, builtRequest.workSpec.backoffPolicy)
            assertEquals(99L, builtRequest.workSpec.input.getLong(AutonomousFactoryWorker.KEY_PROJECT_ID, -1L))
            assertEquals(
                TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION.name,
                builtRequest.workSpec.input.getString(AutonomousFactoryWorker.KEY_TARGET_PLATFORM)
            )
            assertTrue(builtRequest.workSpec.input.getBoolean(AutonomousFactoryWorker.KEY_RESUME, false))
            assertTrue(builtRequest.workSpec.input.getBoolean(AutonomousFactoryWorker.KEY_REQUIRE_FOUNDER_APPROVAL, false))
            assertTrue(builtRequest.tags.contains(WorkManagerFactoryWorkScheduler.TAG_FACTORY_WORK))
            assertTrue(builtRequest.tags.contains(WorkManagerFactoryWorkScheduler.projectTag(99L)))

            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "BgCalc",
                    description = "Background calculator",
                    requirements = "Calculate numeric square values offline",
                    priority = ProjectPriority.HIGH
                )
            )
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "bg_ws"))
            val runStore = FactoryRunStore(File(tempRoot, "bg_runs"))
            val factoryRepo = ProductFactoryRepository(db, aiRepo, BackupExporter(context), wsManager, runStore)

            val gyamaRepo = GyamaRepository(db, BackupExporter(context))
            val settingsRepo = SettingsRepository(context)
            val vm1 = GyamaViewModel(
                repository = gyamaRepo,
                settingsRepository = settingsRepo,
                expansionRegistry = OfflineExpansionRegistry(),
                productFactoryRepository = factoryRepo,
                factoryWorkScheduler = recordingScheduler,
                ioDispatcher = testDispatcher
            )
            val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm1.uiState.collect { }
            }
            advanceUntilIdle()

            // Enqueue via ViewModel (connects to FactoryWorkScheduler, NOT viewModelScope long-running work)
            vm1.startAutonomousFactory(projectId, TargetRuntimePlatform.PORTABLE_WEB_APP, resume = false, requireFounderApproval = false)
            advanceUntilIdle()

            val firstRun = factoryRepo.getRunSnapshot(projectId)!!
            assertEquals(FactoryRunStatus.QUEUED, firstRun.status)
            assertEquals(1, enqueuedEvents.size)

            // Duplicate start call while QUEUED must NOT overwrite runId or schedule duplicate work
            vm1.startAutonomousFactory(projectId, TargetRuntimePlatform.PORTABLE_WEB_APP, resume = false, requireFounderApproval = false)
            advanceUntilIdle()
            assertEquals(firstRun.runId, factoryRepo.getRunSnapshot(projectId)!!.runId)
            assertEquals(1, enqueuedEvents.size)

            // Simulate Activity recreation: cancel vm1 collector, instantiate vm2
            collectJob.cancel()
            val vm2 = GyamaViewModel(
                repository = gyamaRepo,
                settingsRepository = settingsRepo,
                expansionRegistry = OfflineExpansionRegistry(),
                productFactoryRepository = factoryRepo,
                factoryWorkScheduler = recordingScheduler,
                ioDispatcher = testDispatcher
            )
            val collectJob2 = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm2.uiState.collect { }
            }
            advanceUntilIdle()
            assertTrue(projectId in vm2.uiState.value.activeFactoryProjectIds)

            // Execute Worker logic
            val workerResult = AutonomousFactoryWorker.executeFactoryWork(
                repository = factoryRepo,
                projectId = projectId,
                platform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeRequested = true,
                requireFounderApproval = false
            )
            assertEquals(ListenableWorker.Result.success(), workerResult)
            val completed = factoryRepo.getRunSnapshot(projectId)!!
            assertEquals(FactoryRunStatus.COMPLETED, completed.status)
            assertEquals(firstRun.runId, completed.runId)
            exportedFilesToClean += File(completed.zipDeliverablePath)

            // Re-running Worker when already COMPLETED + resumeRequested must be a safe no-op
            val dupResult = AutonomousFactoryWorker.executeFactoryWork(
                repository = factoryRepo,
                projectId = projectId,
                platform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeRequested = true,
                requireFounderApproval = false
            )
            assertEquals(ListenableWorker.Result.success(), dupResult)

            // Verify cancellation cancels both scheduler work and RunStore
            vm2.startAutonomousFactory(projectId, TargetRuntimePlatform.PORTABLE_WEB_APP, resume = false, requireFounderApproval = false)
            advanceUntilIdle()
            vm2.cancelAutonomousFactory(projectId)
            advanceUntilIdle()
            assertTrue(projectId in cancelledProjects)
            assertEquals(FactoryRunStatus.CANCELLED, factoryRepo.getRunSnapshot(projectId)!!.status)
            // Worker must NOT restart a cancelled run
            assertEquals(
                ListenableWorker.Result.failure(),
                AutonomousFactoryWorker.executeFactoryWork(factoryRepo, projectId, TargetRuntimePlatform.PORTABLE_WEB_APP, true, requireFounderApproval = false)
            )
            collectJob2.cancel()
        } finally {
            db.close()
        }
    }

    @Test
    fun workerHandlesProcessDeathInterruptionQuotaPauseRetryAndZeroCostResume() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        var stage2Calls = 0
        var openAiCalls = 0
        var trigger429 = false

        val bundle = buildBundlePayload(
            WebBundleSpec(
                title = "Resume Budget",
                inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"number\" /><button id=\"actionBtn\" type=\"submit\">Add Expense</button></form>",
                storagePrefix = "resume_budget",
                appJs = """
                    function showError(m) { document.getElementById('errorBanner').textContent = m; }
                    let items = loadRecords();
                    function renderBudget() {
                      const total = items.reduce((a, b) => a + b.amount, 0);
                      document.getElementById('outputBox').textContent = 'Total: ' + total;
                    }
                    document.getElementById('mainForm').addEventListener('submit', function(e) {
                      e.preventDefault();
                      const v = parseFloat(document.getElementById('primaryInput').value);
                      if (isNaN(v)) { showError('Invalid expense'); return; }
                      items.push({ amount: v });
                      saveRecords(items);
                      renderBudget();
                    });
                    renderBudget();
                """.trimIndent(),
                testCasesJson = """[{"id":"1","name":"b1"},{"id":"2","name":"b2"},{"id":"3","name":"b3"}]""",
                runTestsAssertJs = "assert(typeof loadRecords === 'function', 'load');"
            )
        )

        val baseMock = createDomainMockHttp(bundle)
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                baseMock.get(url, headers)

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                if (url.contains("openai.com")) {
                    openAiCalls++
                    return Result.failure(AssertionError("Unauthorized paid provider must never execute!"))
                }
                val prompt = extractUserPrompt(jsonBody)
                if (prompt.contains("Analyze this founder request")) {
                    stage2Calls++
                    trigger429 = true
                } else if (prompt.contains("Technical Architect") && trigger429) {
                    return Result.success(
                        AiHttpResponse(
                            429,
                            """{"error":{"message":"TPM rate limit reached"}}""",
                            headers = mapOf("retry-after" to "1")
                        )
                    )
                }
                return baseMock.postJson(url, headers, jsonBody)
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            // Add unapproved paid OpenAI key — must stay blocked during both initial run and resume
            aiRepo.addApiKey("openai", "Paid Key", "sk-proj-unapproved_123456", autoVerify = false)
            aiRepo.discoverModelsForProvider("openai")

            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "BudgetRecovery",
                    description = "Offline budget tool",
                    requirements = "Track expenses and income locally"
                )
            )
            val runsDir = File(tempRoot, "worker_runs")
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "worker_ws"))
            val runStore1 = FactoryRunStore(runsDir)
            val repo1 = ProductFactoryRepository(db, aiRepo, BackupExporter(context), wsManager, runStore1)

            // 1. Worker hits 429 at Stage 4 -> PAUSED_QUOTA + Result.retry(), 0 paid calls
            val res1 = AutonomousFactoryWorker.executeFactoryWork(
                repository = repo1,
                projectId = projectId,
                platform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeRequested = true,
                requireFounderApproval = false
            )
            assertEquals(ListenableWorker.Result.retry(), res1)
            val paused = repo1.getRunSnapshot(projectId)!!
            assertEquals(FactoryRunStatus.PAUSED_QUOTA, paused.status)
            assertEquals(1, stage2Calls)
            assertEquals(0, openAiCalls)

            // 2. Simulate process death while QUEUED/RUNNING on disk -> reopening store marks INTERRUPTED (never COMPLETED)
            runStore1.saveRun(paused.copy(status = FactoryRunStatus.RUNNING))
            val runStoreAfterDeath = FactoryRunStore(runsDir)
            val recovered = runStoreAfterDeath.getRunSnapshot(projectId)!!
            assertEquals(FactoryRunStatus.INTERRUPTED, recovered.status)

            // 3. Clear cooldown and resume via Worker -> completes without duplicating Stage 2 and without paid fallback
            trigger429 = false
            db.aiQuotaUsageDao().getQuotaUsageForProvider("groq").forEach {
                db.aiQuotaUsageDao().upsertUsage(it.copy(cooldownUntilMillis = 1L, resetAtMillis = 1L))
            }
            // Expire the provider-level reset marker too; the test simulates a completed reset.
            db.aiProviderDao().getProviderById("groq")?.let { provider ->
                db.aiProviderDao().updateProvider(provider.copy(quotaResetAt = 1L))
            }
            val repo2 = ProductFactoryRepository(db, aiRepo, BackupExporter(context), wsManager, runStoreAfterDeath)
            val res2 = AutonomousFactoryWorker.executeFactoryWork(
                repository = repo2,
                projectId = projectId,
                platform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeRequested = true,
                requireFounderApproval = false
            )
            assertEquals(
                "Worker resume failed: run=${repo2.getRunSnapshot(projectId)?.status}; error=${repo2.getRunSnapshot(projectId)?.lastErrorSummary}; providerHealth=${db.aiProviderDao().getProviderById("groq")?.healthStatus}; models=${db.aiModelDao().getModelsForProvider("groq").map { it.modelId to it.isEnabled }}",
                ListenableWorker.Result.success(),
                res2
            )
            val completed = repo2.getRunSnapshot(projectId)!!
            assertEquals(FactoryRunStatus.COMPLETED, completed.status)
            assertEquals(1, stage2Calls)
            assertEquals(0, openAiCalls)
            exportedFilesToClean += File(completed.zipDeliverablePath)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 3. Full 17-Stage Acceptance Test Matrix (All 6 Required Scenarios)
    // -------------------------------------------------------------------------

    @Test
    fun acceptanceMatrix_executesAll6ProjectScenariosThrough17StagePipeline() = runTest {
        data class Scenario(
            val label: String,
            val name: String,
            val description: String,
            val requirements: String,
            val bundle: Map<String, String>?,
            val injectInitialError: Boolean = false,
            val expectCompleted: Boolean
        )

        val scenarios = listOf(
            Scenario(
                label = "1. CRUD Task Manager",
                name = "TaskMaster",
                description = "Offline tasks manager",
                requirements = "Add, edit, complete, delete tasks locally",
                bundle = buildBundlePayload(
                    WebBundleSpec(
                        title = "TaskMaster",
                        inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"text\" /><button id=\"actionBtn\" type=\"submit\">Add Task</button></form>",
                        storagePrefix = "taskmaster",
                        appJs = """
                            function escapeHtml(t) { return String(t).replace(/</g, '&lt;'); }
                            function showError(m) { document.getElementById('errorBanner').textContent = m; }
                            let tasks = loadRecords();
                            function addTask(title) {
                              const clean = title.trim();
                              if (clean.length === 0) { showError('Empty task'); return; }
                              tasks.push({ id: Date.now(), title: clean, complete: false });
                              saveRecords(tasks);
                              renderTasks();
                            }
                            function editTask(id, title) { tasks = tasks.map(t => t.id === id ? { ...t, title } : t); saveRecords(tasks); renderTasks(); }
                            function toggleTask(id) { tasks = tasks.map(t => t.id === id ? { ...t, complete: !t.complete } : t); saveRecords(tasks); renderTasks(); }
                            function deleteTask(id) { tasks = tasks.filter(t => t.id !== id); saveRecords(tasks); renderTasks(); }
                            function renderTasks() { document.getElementById('itemsList').innerHTML = tasks.map(t => '<li>' + escapeHtml(t.title) + '</li>').join(''); }
                            document.getElementById('mainForm').addEventListener('submit', function(e) {
                              e.preventDefault();
                              addTask(document.getElementById('primaryInput').value);
                            });
                            renderTasks();
                        """.trimIndent(),
                        testCasesJson = """[{"id":"1","name":"add"},{"id":"2","name":"edit"},{"id":"3","name":"delete"}]""",
                        runTestsAssertJs = "assert(typeof saveRecords === 'function', 'save');"
                    )
                ),
                expectCompleted = true
            ),
            Scenario(
                label = "2. Unit Converter",
                name = "MetricBridge",
                description = "Offline unit converter",
                requirements = "Convert meters to feet and kilograms to pounds",
                bundle = buildBundlePayload(
                    WebBundleSpec(
                        title = "MetricBridge",
                        inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"number\" /><select id=\"unitSel\"><option value=\"m\">m</option></select><button id=\"actionBtn\" type=\"submit\">Convert</button></form>",
                        storagePrefix = "metricbridge",
                        appJs = """
                            function showError(m) { document.getElementById('errorBanner').textContent = m; }
                            function convertMetersToFeet(m) { return m * 3.28084; }
                            function renderConversion(out) { document.getElementById('outputBox').textContent = out.toFixed(2) + ' ft'; }
                            document.getElementById('mainForm').addEventListener('submit', function(e) {
                              e.preventDefault();
                              const v = parseFloat(document.getElementById('primaryInput').value);
                              if (isNaN(v) || !Number.isFinite(v)) { showError('Enter numeric value'); return; }
                              const res = convertMetersToFeet(v);
                              saveRecords([{ v, res }]);
                              renderConversion(res);
                            });
                        """.trimIndent(),
                        testCasesJson = """[{"id":"1","name":"m_to_ft"},{"id":"2","name":"invalid"},{"id":"3","name":"persist"}]""",
                        runTestsAssertJs = "assert(typeof loadRecords === 'function', 'load');"
                    )
                ),
                expectCompleted = true
            ),
            Scenario(
                label = "3. Calculator",
                name = "CalcNova",
                description = "Offline scientific & BMI calculator",
                requirements = "Calculate BMI and arithmetic formulas locally",
                bundle = buildBundlePayload(
                    WebBundleSpec(
                        title = "CalcNova",
                        inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"number\" /><button id=\"actionBtn\" type=\"submit\">Calculate</button></form>",
                        storagePrefix = "calcnova",
                        appJs = """
                            function showError(m) { document.getElementById('errorBanner').textContent = m; }
                            function computeBmi(kg) { return kg / (1.75 * 1.75); }
                            function renderFormula(bmi) { document.getElementById('outputBox').textContent = 'BMI: ' + bmi.toFixed(1); }
                            document.getElementById('mainForm').addEventListener('submit', function(e) {
                              e.preventDefault();
                              const w = parseFloat(document.getElementById('primaryInput').value);
                              if (isNaN(w) || w <= 0) { showError('Enter valid weight'); return; }
                              const bmi = computeBmi(w);
                              saveRecords([{ w, bmi }]);
                              renderFormula(bmi);
                            });
                        """.trimIndent(),
                        testCasesJson = """[{"id":"1","name":"bmi"},{"id":"2","name":"zero"},{"id":"3","name":"storage"}]""",
                        runTestsAssertJs = "assert(typeof saveRecords === 'function', 'save');"
                    )
                ),
                expectCompleted = true
            ),
            Scenario(
                label = "4. Budget Management Tool",
                name = "WealthLedger",
                description = "Personal budget and expense tool",
                requirements = "Track monthly budget, expenses, income, and categories",
                bundle = buildBundlePayload(
                    WebBundleSpec(
                        title = "WealthLedger",
                        inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"number\" /><select id=\"catSel\"><option value=\"Food\">Food</option></select><button id=\"actionBtn\" type=\"submit\">Save</button></form>",
                        storagePrefix = "wealthledger",
                        appJs = """
                            function escapeHtml(t) { return String(t).replace(/</g, '&lt;'); }
                            function showError(m) { document.getElementById('errorBanner').textContent = m; }
                            let ledger = loadRecords();
                            function computeBudgetBalance(rows) { return rows.reduce((s, r) => s + r.amount, 0); }
                            function renderBudget() {
                              document.getElementById('outputBox').textContent = 'Balance: ' + computeBudgetBalance(ledger);
                              document.getElementById('itemsList').innerHTML = ledger.map(r => '<li>' + escapeHtml(r.category) + '</li>').join('');
                            }
                            document.getElementById('mainForm').addEventListener('submit', function(e) {
                              e.preventDefault();
                              const amount = parseFloat(document.getElementById('primaryInput').value);
                              if (isNaN(amount)) { showError('Invalid expense'); return; }
                              const category = document.getElementById('catSel').value;
                              ledger.push({ amount, category });
                              saveRecords(ledger);
                              renderBudget();
                            });
                            renderBudget();
                        """.trimIndent(),
                        testCasesJson = """[{"id":"1","name":"expense"},{"id":"2","name":"category"},{"id":"3","name":"balance"}]""",
                        runTestsAssertJs = "assert(typeof loadRecords === 'function', 'load');"
                    )
                ),
                expectCompleted = true
            ),
            Scenario(
                label = "5. Notes Application",
                name = "InkVault",
                description = "Personal offline markdown notes studio",
                requirements = "Create, search, and persist notes locally",
                bundle = buildBundlePayload(
                    WebBundleSpec(
                        title = "InkVault Notes",
                        inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"text\" /><button id=\"actionBtn\" type=\"submit\">Save Note</button></form>",
                        storagePrefix = "inkvault_notes",
                        appJs = """
                            function escapeHtml(t) { return String(t).replace(/</g, '&lt;'); }
                            function showError(m) { document.getElementById('errorBanner').textContent = m; }
                            let notes = loadRecords();
                            function searchNotes(query) { return notes.filter(n => n.body.toLowerCase().includes(query.toLowerCase())); }
                            function renderNotes() {
                              document.getElementById('outputBox').textContent = 'Notes: ' + notes.length;
                              document.getElementById('itemsList').innerHTML = notes.map(n => '<li>' + escapeHtml(n.body) + '</li>').join('');
                            }
                            document.getElementById('mainForm').addEventListener('submit', function(e) {
                              e.preventDefault();
                              const body = document.getElementById('primaryInput').value.trim();
                              if (body.length === 0) { showError('Note cannot be empty'); return; }
                              notes.push({ body });
                              saveRecords(notes);
                              renderNotes();
                            });
                            renderNotes();
                        """.trimIndent(),
                        testCasesJson = """[{"id":"1","name":"create_note"},{"id":"2","name":"search_notes"},{"id":"3","name":"persist_notes"}]""",
                        runTestsAssertJs = "assert(typeof loadRecords === 'function', 'load');"
                    )
                ),
                expectCompleted = true
            ),
            Scenario(
                label = "6. Uncommon Project + Repair Loop",
                name = "Zorblax V9",
                description = "Sleek offline daily utility",
                requirements = "Generate strong random passwords and copy to clipboard smoothly",
                bundle = buildBundlePayload(
                    WebBundleSpec(
                        title = "Password Utility",
                        inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"number\" value=\"16\" /><button id=\"actionBtn\" type=\"submit\">Generate</button></form>",
                        storagePrefix = "zorblax_pw",
                        appJs = """
                            function showError(m) { document.getElementById('errorBanner').textContent = m; }
                            function generatePassword(len) {
                              const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#';
                              let out = '';
                              for (let i = 0; i < len; i++) out += chars[Math.floor(Math.random() * chars.length)];
                              return out;
                            }
                            function copyToClipboard(val) {
                              if (navigator.clipboard) navigator.clipboard.writeText(val);
                              document.getElementById('outputBox').textContent = val;
                            }
                            document.getElementById('mainForm').addEventListener('submit', function(e) {
                              e.preventDefault();
                              const len = parseInt(document.getElementById('primaryInput').value, 10);
                              if (isNaN(len) || len < 8) { showError('Length must be >= 8'); return; }
                              const pw = generatePassword(len);
                              saveRecords([{ len }]);
                              copyToClipboard(pw);
                            });
                        """.trimIndent(),
                        testCasesJson = """[{"id":"1","name":"len"},{"id":"2","name":"copy"},{"id":"3","name":"guard"}]""",
                        runTestsAssertJs = "assert(typeof loadRecords === 'function', 'load');"
                    )
                ),
                injectInitialError = true,
                expectCompleted = true
            ),
            Scenario(
                label = "7. Complex Multi-Feature Analytics Dashboard",
                name = "KinetixPulse",
                description = "Portable metrics hub with interactive filtering",
                requirements = "Build analytics dashboard with search, category filter, bar chart, and csv export",
                bundle = buildBundlePayload(
                    WebBundleSpec(
                        title = "KinetixPulse Dashboard",
                        inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"text\" /><select id=\"catFilter\"><option value=\"all\">all</option></select><button id=\"actionBtn\" type=\"submit\">Export CSV</button></form>",
                        storagePrefix = "kinetix_dash",
                        appJs = """
                            function escapeHtml(t) { return String(t).replace(/</g, '&lt;'); }
                            function showError(m) { document.getElementById('errorBanner').textContent = m; }
                            let rows = loadRecords();
                            function filterCategory(query, category) {
                              return rows.filter(r => r.label.toLowerCase().includes(query.toLowerCase()) && (category === 'all' || r.category === category));
                            }
                            function renderChartAndCsv() {
                              document.getElementById('outputBox').textContent = 'Chart metrics CSV ready: ' + rows.length;
                              document.getElementById('itemsList').innerHTML = rows.map(r => '<li>' + escapeHtml(r.label) + '</li>').join('');
                            }
                            document.getElementById('mainForm').addEventListener('submit', function(e) {
                              e.preventDefault();
                              const query = document.getElementById('primaryInput').value.trim();
                              if (query.length === 0) { showError('Enter metric search filter'); return; }
                              rows.push({ label: query, category: document.getElementById('catFilter').value });
                              saveRecords(rows);
                              filterCategory(query, 'all');
                              renderChartAndCsv();
                            });
                            renderChartAndCsv();
                        """.trimIndent(),
                        testCasesJson = """[{"id":"1","name":"search"},{"id":"2","name":"category_filter"},{"id":"3","name":"csv_chart"}]""",
                        runTestsAssertJs = "assert(typeof saveRecords === 'function', 'save');"
                    )
                ),
                expectCompleted = true
            ),
            Scenario(
                label = "8. Missing or Invalid Requirements",
                name = "InvalidSpecApp",
                description = "",
                requirements = "???",
                bundle = null,
                expectCompleted = false
            )
        )

        for ((idx, sc) in scenarios.withIndex()) {
            val db = buildInMemoryDb()
            val keyManager = ApiKeyManager(MemorySecretStore())
            val bundle = sc.bundle
            val effectiveBundle = if (sc.injectInitialError && bundle != null) {
                bundle.toMutableMap().apply {
                    this["app.js"] = bundle["app.js"]!!.replace(
                        "document.getElementById('outputBox')",
                        "document.getElementById('nonExistentOutputId')"
                    )
                }
            } else {
                bundle ?: emptyMap()
            }
            val mockHttp = createDomainMockHttp(
                bundle = effectiveBundle,
                onRepair = if (sc.injectInitialError && bundle != null) { _ -> bundle["app.js"]!! } else null
            )

            try {
                val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
                setupVerifiedFreeGroq(aiRepo)

                val projectId = db.projectDao().insertProject(
                    ProjectEntity(
                        name = sc.name,
                        description = sc.description,
                        requirements = sc.requirements,
                        priority = ProjectPriority.HIGH
                    )
                )
                val wsManager = FactoryWorkspaceManager(File(tempRoot, "matrix_ws_$idx"))
                val runStore = FactoryRunStore(File(tempRoot, "matrix_runs_$idx"))
                val factoryRepo = ProductFactoryRepository(db, aiRepo, BackupExporter(context), wsManager, runStore)

                val run = factoryRepo.startOrResumeRun(projectId, requireFounderApproval = false)
                val deliverables = db.deliverableDao().observeDeliverables().first().filter { it.projectId == projectId }
                val projectState = db.projectDao().getProjectById(projectId)!!

                if (sc.expectCompleted) {
                    assertEquals("${sc.label} status", FactoryRunStatus.COMPLETED, run.status)
                    assertEquals("${sc.label} Room status", ProjectStatus.COMPLETED, projectState.status)
                    assertEquals("${sc.label} 17 stages", 17, run.stages.size)
                    assertTrue("${sc.label} no pending/failed stages", run.stages.none { it.status == StageStatus.PENDING || it.status == StageStatus.FAILED })
                    assertNotNull(run.buildReport)
                    assertTrue("${sc.label} build passed", run.buildReport!!.passed)
                    assertNotNull(run.testReport)
                    assertTrue("${sc.label} QA passed", run.testReport!!.passed)
                    assertEquals("${sc.label} 8/8 QA", 8, run.testReport!!.passedTests)
                    assertNotNull(run.securityReport)
                    assertTrue("${sc.label} security passed", run.securityReport!!.passed)
                    if (sc.injectInitialError) {
                        assertEquals(1, run.fixAttemptsCount)
                        assertEquals("VERIFIED_FIX", run.recoveryHistory.single().outcome)
                    } else {
                        assertEquals(0, run.fixAttemptsCount)
                    }

                    val zipFile = File(run.zipDeliverablePath)
                    exportedFilesToClean += zipFile
                    assertTrue("${sc.label} physical ZIP exists", zipFile.exists() && zipFile.length() > 0L)
                    val entries = wsManager.validatePhysicalZipFile(zipFile, ProductFactoryRepository.REQUIRED_DELIVERY_ZIP_ENTRIES).getOrThrow()
                    assertTrue(entries.contains("index.html"))
                    assertTrue(entries.contains("styles.css"))
                    assertTrue(entries.contains("storage.js"))
                    assertTrue(entries.contains("app.js"))
                    assertTrue(entries.contains("tests/tests.json"))
                    assertTrue(entries.contains("tests/run_tests.html"))
                    assertTrue(entries.contains("docs/README.md"))
                    assertTrue(entries.contains("docs/ARCHITECTURE.md"))
                    assertTrue(entries.contains("docs/USER_GUIDE.md"))
                    assertTrue(entries.contains("docs/BUILD_TEST_REPORT.md"))
                    assertTrue(entries.contains("docs/BLUEPRINT.json"))
                    for (teamRole in listOf(
                        FactoryAgentRole.FRONTEND_AGENT,
                        FactoryAgentRole.DATABASE_AGENT,
                        FactoryAgentRole.BACKEND_AGENT,
                        FactoryAgentRole.QA_AGENT
                    )) {
                        assertEquals(
                            "${sc.label} ${teamRole.name} completed",
                            AgentExecutionStatus.COMPLETED,
                            run.agentExecutions.first { it.role == teamRole }.status
                        )
                    }
                    assertEquals("${sc.label} deliverable registered", 1, deliverables.size)
                    assertEquals(zipFile.absolutePath, deliverables.single().filePath)
                } else {
                    assertEquals("${sc.label} must fail", FactoryRunStatus.FAILED, run.status)
                    assertEquals("${sc.label} Room status", ProjectStatus.ON_HOLD, projectState.status)
                    assertEquals(StageStatus.FAILED, run.stages.first { it.stage == FactoryStage.FOUNDER_COMMAND }.status)
                    assertTrue("${sc.label} no ZIP path", run.zipDeliverablePath.isBlank())
                    assertEquals("${sc.label} no deliverables", 0, deliverables.size)
                }
            } finally {
                db.close()
            }
        }
    }

    // -------------------------------------------------------------------------
    // 4. Security & Integrity Regression (SecurePrefs commit check & ZIP entry guard)
    // -------------------------------------------------------------------------

    @Test
    fun securePrefsFailsClosedOnCommitFailureAndZipValidatorRejectsDriveColonEntries() {
        val failingCommitEditor = object : SharedPreferences.Editor {
            override fun putString(key: String?, value: String?) = this
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = this
            override fun putLong(key: String?, value: Long) = this
            override fun putFloat(key: String?, value: Float) = this
            override fun putBoolean(key: String?, value: Boolean) = this
            override fun remove(key: String?) = this
            override fun clear() = this
            override fun commit(): Boolean = false
            override fun apply() = Unit
        }
        val failingPrefs = object : SharedPreferences {
            override fun getAll() = emptyMap<String, Any?>()
            override fun getString(key: String?, defValue: String?) = defValue
            override fun getStringSet(key: String?, defValues: MutableSet<String>?) = defValues
            override fun getInt(key: String?, defValue: Int) = defValue
            override fun getLong(key: String?, defValue: Long) = defValue
            override fun getFloat(key: String?, defValue: Float) = defValue
            override fun getBoolean(key: String?, defValue: Boolean) = defValue
            override fun contains(key: String?) = false
            override fun edit(): SharedPreferences.Editor = failingCommitEditor
            override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
            override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        }

        val securePrefs = SecurePrefs(prefsFactory = { failingPrefs })
        try {
            securePrefs.remove("k1")
            fail("Expected SecureStorageUnavailableException on remove commit failure")
        } catch (_: SecureStorageUnavailableException) {
            // expected
        }
        try {
            securePrefs.clearAll()
            fail("Expected SecureStorageUnavailableException on clearAll commit failure")
        } catch (_: SecureStorageUnavailableException) {
            // expected
        }

        val badZip = File(tempRoot, "drive_escape.zip")
        ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                zos.putNextEntry(ZipEntry("C:evil.txt"))
                zos.write("bad".toByteArray())
                zos.closeEntry()
            }
            badZip.writeBytes(baos.toByteArray())
        }
        val validation = FactoryWorkspaceManager.validateZipFile(badZip)
        assertTrue(validation.isFailure)
        assertTrue(validation.exceptionOrNull() is SecurityException)
    }

    // -------------------------------------------------------------------------
    // 5. Stage 8 Non-Compliant Model Recovery & Non-Web Application Targets
    // -------------------------------------------------------------------------

    @Test
    fun stage8AvoidsAlphabeticalAllamDefaultAndRecoversFromMalformedOutputOrHtmlCssFences() = runTest {
        // Verify fence-only ```html + ```css extraction works without ===FILE: headers
        val bareFencedResponse = """
            Here is your app:
            ```html
            <!DOCTYPE html><html><body><input id="n" /><button id="b">Go</button></body></html>
            ```
            ```css
            body { background: #111; color: #fff; padding: 12px; margin: 0; font-family: sans-serif; }
            ```
        """.trimIndent()
        val extracted = com.gyama.app.core.factory.FactoryCodeRepairEngine.extractMarkedFiles(
            text = bareFencedResponse,
            expectedFiles = listOf("index.html", "styles.css")
        )
        assertTrue(extracted.containsKey("index.html"))
        assertTrue(extracted.containsKey("styles.css"))

        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        var allamCalls = 0
        var llamaCalls = 0

        val calcBundle = buildBundlePayload(
            WebBundleSpec(
                title = "Scientific Calc",
                inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"number\" /><button id=\"actionBtn\" type=\"submit\">Calc</button></form>",
                storagePrefix = "allam_recovery",
                appJs = """
                    function showError(m) { document.getElementById('errorBanner').textContent = m; }
                    function convertUnit(v) { return v * 2.54; }
                    function renderOut(v) { document.getElementById('outputBox').textContent = 'Result: ' + v; }
                    document.getElementById('mainForm').addEventListener('submit', function(e) {
                      e.preventDefault();
                      const v = parseFloat(document.getElementById('primaryInput').value);
                      if (isNaN(v)) { showError('Invalid number'); return; }
                      const out = convertUnit(v);
                      saveRecords([{ v, out }]);
                      renderOut(out);
                    });
                """.trimIndent(),
                testCasesJson = """[{"id":"1","name":"c1"},{"id":"2","name":"c2"},{"id":"3","name":"c3"}]""",
                runTestsAssertJs = "assert(typeof saveRecords === 'function', 'save');"
            )
        )
        val baseMock = createDomainMockHttp(calcBundle)
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(
                    AiHttpResponse(
                        200,
                        """{"data":[{"id":"allam-2-7b","context_window":4096},{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""
                    )
                )

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val model = JSONObject(jsonBody).optString("model")
                val prompt = extractUserPrompt(jsonBody)
                if (model == "allam-2-7b") {
                    allamCalls++
                    // Simulate allam-2-7b returning useless prose for Frontend Specialist Team
                    if (prompt.contains("Frontend Specialist Team")) {
                        return Result.success(aiTextResponse("Sure, I can help design an HTML interface for your calculator!", tokens = 25))
                    }
                }
                if (model == "llama-3.3-70b-versatile") {
                    llamaCalls++
                }
                return baseMock.postJson(url, headers, jsonBody)
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            aiRepo.seedBuiltInCatalogIfNeeded()
            aiRepo.addApiKey("groq", "Groq Key", "gsk_allam_test_123456", autoVerify = false).getOrThrow()
            aiRepo.discoverModelsForProvider("groq").getOrThrow()

            // Default must prefer coding model llama-3.3-70b-versatile over alphabetical allam-2-7b
            val discoveredModels = db.aiModelDao().getModelsForProvider("groq")
            assertTrue(discoveredModels.first { it.modelId == "llama-3.3-70b-versatile" }.isDefault)
            assertFalse(discoveredModels.first { it.modelId == "allam-2-7b" }.isDefault)

            // Even if user explicitly set allam-2-7b as default and it returns prose on Team 1,
            // Stage 8 retries & fails over to llama-3.3-70b-versatile seamlessly.
            aiRepo.setDefaultModel(discoveredModels.first { it.modelId == "allam-2-7b" })
            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "CalcRetry", description = "engineering", requirements = "unit converter", priority = ProjectPriority.HIGH)
            )
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "allam_ws"))
            val runStore = FactoryRunStore(File(tempRoot, "allam_runs"))
            val factoryRepo = ProductFactoryRepository(db, aiRepo, BackupExporter(context), wsManager, runStore)
            val run = factoryRepo.startOrResumeRun(projectId, TargetRuntimePlatform.PORTABLE_WEB_APP, requireFounderApproval = false)

            assertEquals("Run failed: ${run.lastErrorSummary}", FactoryRunStatus.COMPLETED, run.status)
            assertTrue("Expected retry failover onto llama-3.3-70b-versatile", llamaCalls > 0)
            assertTrue(allamCalls >= 1)
            exportedFilesToClean += File(run.zipDeliverablePath)
        } finally {
            db.close()
        }
    }

    @Test
    fun nonWebAndroidNativeKotlinTargetProducesKotlinComposePackageWithZeroWebFiles() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("Android Jetpack Compose UI") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/main/java/com/generated/app/MainActivity.kt===
                            package com.generated.app
                            import android.os.Bundle
                            import androidx.activity.ComponentActivity
                            import androidx.activity.compose.setContent
                            class MainActivity : ComponentActivity() {
                                override fun onCreate(savedInstanceState: Bundle?) {
                                    super.onCreate(savedInstanceState)
                                    setContent { ConverterScreen() }
                                }
                            }
                            fun ConverterScreen() {}
                            ===END_FILE===
                            ===FILE: app/build.gradle.kts===
                            plugins { id("com.android.application") }
                            android { namespace = "com.generated.app" }
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("AppStorage.kt") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/main/java/com/generated/app/AppStorage.kt===
                            package com.generated.app
                            import java.io.File
                            object AppStorage {
                                fun loadHistory(file: File): List<String> = try { file.readLines() } catch (_: Exception) { emptyList() }
                                fun saveHistory(file: File, lines: List<String>) { try { file.writeText(lines.joinToString("\n")) } catch (_: Exception) {} }
                            }
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("AppLogic.kt") && prompt.contains("AndroidManifest.xml") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/main/java/com/generated/app/AppLogic.kt===
                            package com.generated.app
                            object AppLogic {
                                fun convertMetersToFeet(raw: String): Result<Double> {
                                    val v = raw.trim().toDoubleOrNull() ?: return Result.failure(IllegalArgumentException("Invalid numeric input"))
                                    return Result.success(v * 3.28084)
                                }
                                fun formatUnitOutput(ft: Double): String = "%.2f ft".format(ft)
                            }
                            ===END_FILE===
                            ===FILE: app/src/main/AndroidManifest.xml===
                            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                                <application android:label="CalcNative">
                                    <activity android:name=".MainActivity" />
                                </application>
                            </manifest>
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("AppLogicTest.kt") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/test/java/com/generated/app/AppLogicTest.kt===
                            package com.generated.app
                            import org.junit.Assert.assertTrue
                            import org.junit.Test
                            class AppLogicTest {
                                @Test fun testConvert() { assertTrue(AppLogic.convertMetersToFeet("2").isSuccess) }
                            }
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    else -> Result.success(aiTextResponse("Kotlin Compose architecture for offline engineering unit converter."))
                }
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "KotlinCalc", description = "Native engineering app", requirements = "Convert meters to feet")
            )
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "kt_ws"))
            val runStore = FactoryRunStore(File(tempRoot, "kt_runs"))
            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                BackupExporter(context),
                wsManager,
                runStore,
                androidBuildRunner = verifiedAndroidBuildStub()
            )

            val run = factoryRepo.startOrResumeRun(projectId, TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN, requireFounderApproval = false)
            assertEquals(
                "Android Kotlin failed: ${run.lastErrorSummary} | build=${run.buildReport?.diagnostics} | failedTests=${run.testReport?.cases?.filter { !it.passed }} | recovery=${run.recoveryHistory}",
                FactoryRunStatus.COMPLETED,
                run.status
            )
            assertTrue("Build failed: ${run.buildReport?.diagnostics}", run.buildReport!!.passed)
            assertTrue("Test failed: ${run.testReport?.cases?.filter { !it.passed }}", run.testReport!!.passed)
            assertEquals(8, run.testReport!!.passedTests)
            assertTrue(run.securityReport!!.passed)

            val zipFile = File(run.zipDeliverablePath)
            exportedFilesToClean += zipFile
            val entries = wsManager.validatePhysicalZipFile(zipFile, TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN.requiredDeliveryZipEntries).getOrThrow()
            assertTrue(entries.contains("app/src/main/java/com/generated/app/MainActivity.kt"))
            assertTrue(entries.contains("app/src/main/java/com/generated/app/AppLogic.kt"))
            assertTrue(entries.contains("app/src/main/AndroidManifest.xml"))
            assertFalse("Must NOT contain web index.html", entries.contains("index.html"))
            assertFalse("Must NOT contain web app.js", entries.contains("app.js"))
        } finally {
            db.close()
        }
    }

    @Test
    fun nonWebPythonCliTargetProducesPurePythonPackageWithZeroWebFiles() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("Python CLI / Desktop UI") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: main.py===
                            from storage import load_data, save_data
                            from app_logic import calculate_bmi

                            def main():
                                raw = input("Weight (kg): ").strip()
                                result = calculate_bmi(raw)
                                save_data([result])
                                print(result)

                            if __name__ == '__main__':
                                main()
                            ===END_FILE===
                            ===FILE: requirements.txt===
                            # Pure Python stdlib
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("storage.py") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: storage.py===
                            import json
                            from pathlib import Path

                            def load_data(path="data.json"):
                                try:
                                    return json.loads(Path(path).read_text())
                                except Exception:
                                    return []

                            def save_data(items, path="data.json"):
                                try:
                                    Path(path).write_text(json.dumps(items))
                                except Exception:
                                    pass
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("app_logic.py") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app_logic.py===
                            def calculate_bmi(raw_weight):
                                clean = str(raw_weight).strip()
                                if not clean:
                                    raise ValueError("Empty weight")
                                kg = float(clean)
                                return round(kg / (1.75 * 1.75), 2)

                            def format_formula(val):
                                return f"BMI={val}"
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("tests/test_app.py") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: tests/test_app.py===
                            import unittest
                            from app_logic import calculate_bmi

                            class AppTests(unittest.TestCase):
                                def test_bmi(self):
                                    self.assertEqual(calculate_bmi("70"), 22.86)
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    else -> Result.success(aiTextResponse("Pure Python CLI architecture for offline BMI calculator."))
                }
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "PyBmi", description = "Python utility", requirements = "Calculate BMI cleanly")
            )
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "py_ws"))
            val runStore = FactoryRunStore(File(tempRoot, "py_runs"))
            val factoryRepo = ProductFactoryRepository(db, aiRepo, BackupExporter(context), wsManager, runStore)

            val run = factoryRepo.startOrResumeRun(projectId, TargetRuntimePlatform.PYTHON_CLI_DESKTOP, requireFounderApproval = false)
            assertEquals(FactoryRunStatus.COMPLETED, run.status)
            assertTrue(run.buildReport!!.passed)
            assertTrue(run.testReport!!.passed)
            assertEquals(8, run.testReport!!.passedTests)
            assertTrue(run.securityReport!!.passed)

            val zipFile = File(run.zipDeliverablePath)
            exportedFilesToClean += zipFile
            val entries = wsManager.validatePhysicalZipFile(zipFile, TargetRuntimePlatform.PYTHON_CLI_DESKTOP.requiredDeliveryZipEntries).getOrThrow()
            assertTrue(entries.contains("main.py"))
            assertTrue(entries.contains("storage.py"))
            assertTrue(entries.contains("app_logic.py"))
            assertTrue(entries.contains("tests/test_app.py"))
            assertFalse("Must NOT contain web index.html", entries.contains("index.html"))
        } finally {
            db.close()
        }
    }

    @Test
    fun androidKotlinLexerHandlesStringsCommentsAndCustomPackageWithoutFalseSyntaxErrors() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("Android Jetpack Compose UI") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/main/java/com/gyama/generated/app/MainActivity.kt===
                            package com.gyama.generated.app
                            import android.os.Bundle
                            import androidx.activity.ComponentActivity
                            import androidx.activity.compose.setContent
                            // Brace inside comment: { should not fail lexer
                            /* Nested /* { */ comment */
                            class MainActivity : ComponentActivity() {
                                override fun onCreate(savedInstanceState: Bundle?) {
                                    super.onCreate(savedInstanceState)
                                    val openBrace = '{'
                                    val jsonTemplate = "{\"status\":\"ok\"}"
                                    val greeting = "Count=${'$'}{1 + 1}"
                                    setContent { ConverterScreen(greeting, openBrace, jsonTemplate) }
                                }
                            }
                            fun ConverterScreen(a: String, b: Char, c: String) {}
                            ===END_FILE===
                            ===FILE: build.gradle.kts===
                            plugins { id("com.android.application") }
                            android { namespace = "com.gyama.generated.app" }
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("AppStorage.kt") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/main/java/com/gyama/generated/app/AppStorage.kt===
                            package com.gyama.generated.app
                            import java.io.File
                            object AppStorage {
                                private val EMPTY_JSON = "{}"
                                fun loadCalls(file: File): List<String> = try { file.readLines() } catch (_: Exception) { emptyList() }
                                fun saveCalls(file: File, lines: List<String>) { try { file.writeText(lines.joinToString("\n")) } catch (_: Exception) {} }
                            }
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("AppLogic.kt") && prompt.contains("AndroidManifest.xml") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/main/java/com/gyama/generated/app/AppDomainLogic.kt===
                            package com.gyama.generated.app
                            object AppDomainLogic {
                                fun recordAudioCall(source: String): Result<String> {
                                    if (source.isBlank()) return Result.failure(IllegalArgumentException("Blank source"))
                                    return Result.success("Recorded:${'$'}source")
                                }
                                fun listChannels(): List<String> = listOf("whatsapp", "normal", "application audio call")
                            }
                            ===END_FILE===
                            ===FILE: app/src/main/AndroidManifest.xml===
                            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                                <application android:label="CallRecorder">
                                    <activity android:name=".MainActivity" />
                                </application>
                            </manifest>
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("AppLogicTest.kt") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/test/java/com/gyama/generated/app/AppLogicTest.kt===
                            package com.gyama.generated.app
                            import org.junit.Assert.assertTrue
                            import org.junit.Test
                            class AppLogicTest {
                                @Test fun testChannels() { assertTrue(AppDomainLogic.listChannels().isNotEmpty()) }
                            }
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    else -> Result.success(aiTextResponse("1. WhatsApp call capture\n2. Normal voice call recording\n3. Application audio recording"))
                }
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "call recording",
                    description = "recording of any call",
                    requirements = "record whatsapp, normal, any application audio call"
                )
            )
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "kt_custom_pkg_ws"))
            val runStore = FactoryRunStore(File(tempRoot, "kt_custom_pkg_runs"))
            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                BackupExporter(context),
                wsManager,
                runStore,
                androidBuildRunner = verifiedAndroidBuildStub()
            )

            val run = factoryRepo.startOrResumeRun(projectId, TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN, requireFounderApproval = false)
            assertEquals("Failed: ${run.lastErrorSummary}", FactoryRunStatus.COMPLETED, run.status)
            assertTrue("Build diags: ${run.buildReport?.diagnostics}", run.buildReport!!.passed)
            assertTrue("Test failures: ${run.testReport?.cases?.filter { !it.passed }}", run.testReport!!.passed)

            // Also verify dynamic Stage 6 task count (> 6)
            val tasks = db.taskDao().getTasksForProjectSnapshot(projectId)
            assertTrue("Expected > 6 tasks for call recording, got ${tasks.size}", tasks.size > 6)
            assertTrue(tasks.any { it.title.startsWith("[FEATURE]") })
            assertTrue("All planned tasks should finish DONE", tasks.all { it.status == com.gyama.app.core.domain.TaskStatus.DONE })
            exportedFilesToClean += File(run.zipDeliverablePath)
        } finally {
            db.close()
        }
    }

    @Test
    fun stage13RecoversAfterFirstMalformedResponseViaFormatRetry() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        var brokenStorageReturned = false
        var repairCalls = 0
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(
                    AiHttpResponse(
                        200,
                        """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072},{"id":"openai/gpt-oss-120b","context_window":131072}]}"""
                    )
                )

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("Android Jetpack Compose UI") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/main/java/com/generated/app/MainActivity.kt===
                            package com.generated.app
                            import android.os.Bundle
                            import androidx.activity.ComponentActivity
                            import androidx.activity.compose.setContent
                            class MainActivity : ComponentActivity() {
                                override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { AppScreen() } }
                            }
                            fun AppScreen() {}
                            ===END_FILE===
                            ===FILE: app/build.gradle.kts===
                            plugins { id("com.android.application") }
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("Autonomous Bug-Fixing Engineer") -> {
                        repairCalls++
                        // First repair attempt returns non-structured prose; strict retry succeeds
                        Result.success(aiTextResponse("To fix AppStorage.kt, add a closing brace at the end of saveData."))
                    }
                    prompt.contains("Return ONLY the complete repaired") -> {
                        repairCalls++
                        Result.success(
                            aiTextResponse(
                                """
                                ===FILE: app/src/main/java/com/generated/app/AppStorage.kt===
                                package com.generated.app
                                import java.io.File
                                object AppStorage {
                                    fun load(file: File): List<String> = try { file.readLines() } catch (_: Exception) { emptyList() }
                                }
                                ===END_FILE===
                                """.trimIndent()
                            )
                        )
                    }
                    prompt.contains("AppStorage.kt") -> {
                        brokenStorageReturned = true
                        // Deliberate real syntax error (unclosed `{`) on first generation
                        Result.success(
                            aiTextResponse(
                                """
                                ===FILE: app/src/main/java/com/generated/app/AppStorage.kt===
                                package com.generated.app
                                import java.io.File
                                object AppStorage {
                                    fun load(file: File): List<String> = try { file.readLines() } catch (_: Exception) { emptyList() }
                                ===END_FILE===
                                """.trimIndent()
                            )
                        )
                    }
                    prompt.contains("AppLogic.kt") && prompt.contains("AndroidManifest.xml") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/main/java/com/generated/app/AppLogic.kt===
                            package com.generated.app
                            object AppLogic {
                                fun convertMetersToFeet(raw: String): Result<Double> {
                                    val v = raw.trim().toDoubleOrNull() ?: return Result.failure(IllegalArgumentException("bad"))
                                    return Result.success(v * 3.28084)
                                }
                                fun label(v: Double): String = "${'$'}v ft"
                            }
                            ===END_FILE===
                            ===FILE: app/src/main/AndroidManifest.xml===
                            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                                <application android:label="RetryKt"><activity android:name=".MainActivity" /></application>
                            </manifest>
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    prompt.contains("AppLogicTest.kt") -> Result.success(
                        aiTextResponse(
                            """
                            ===FILE: app/src/test/java/com/generated/app/AppLogicTest.kt===
                            package com.generated.app
                            import org.junit.Assert.assertTrue
                            import org.junit.Test
                            class AppLogicTest { @Test fun ok() { assertTrue(AppLogic.convertMetersToFeet("1").isSuccess) } }
                            ===END_FILE===
                            """.trimIndent()
                        )
                    )
                    else -> Result.success(aiTextResponse("Kotlin converter specification"))
                }
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "RetryRepair", description = "unit tool", requirements = "convert meters to feet")
            )
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "repair_retry_ws"))
            val runStore = FactoryRunStore(File(tempRoot, "repair_retry_runs"))
            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                BackupExporter(context),
                wsManager,
                runStore,
                androidBuildRunner = verifiedAndroidBuildStub()
            )

            val run = factoryRepo.startOrResumeRun(projectId, TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN, requireFounderApproval = false)
            assertTrue(brokenStorageReturned)
            assertTrue("Expected Stage 13 format retry calls >= 2, got $repairCalls", repairCalls >= 2)
            assertEquals("Run failed: ${run.lastErrorSummary}", FactoryRunStatus.COMPLETED, run.status)
            assertEquals("VERIFIED_FIX", run.recoveryHistory.last().outcome)
            exportedFilesToClean += File(run.zipDeliverablePath)
        } finally {
            db.close()
        }
    }

    @Test
    fun ownerModelAcceptanceMovesModelOutOfRejectedAndPersistsThroughFailures() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(
                    AiHttpResponse(
                        200,
                        """{"data":[{"id":"paid-custom-model","context_window":65536}]}"""
                    )
                )

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val model = JSONObject(jsonBody).optString("model")
                return if (model == "paid-custom-model") {
                    Result.success(aiTextResponse("Accepted by owner OK", tokens = 18))
                } else {
                    Result.failure(IllegalStateException("Unexpected model"))
                }
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            aiRepo.seedBuiltInCatalogIfNeeded()
            aiRepo.addApiKey("groq", "Groq Key", "gsk_owner_accept_test_123456", autoVerify = false).getOrThrow()
            aiRepo.discoverModelsForProvider("groq").getOrThrow()

            // Simulate the model previously failing with MODEL_ACCESS_DENIED (which puts it in Rejected)
            val discovered = db.aiModelDao().findByProviderAndModelId("groq", "paid-custom-model")!!
            db.aiModelDao().updateModel(
                discovered.copy(
                    isEnabled = false,
                    retryEligible = false,
                    accountAccessStatus = "UNAVAILABLE",
                    lastErrorCategory = "MODEL_ACCESS_DENIED",
                    statusReason = "Access denied earlier"
                )
            )

            var bundle = aiRepo.observeProviderBundles().first().first { it.provider.id == "groq" }
            assertTrue("Expected model in rejected list initially", bundle.rejectedModels.any { it.modelId == "paid-custom-model" })
            assertFalse(bundle.workingModels.any { it.modelId == "paid-custom-model" })

            // Owner explicitly accepts the model -> must be marked Accepted by Kalpesh (Owner) and move out of Rejected
            aiRepo.acceptModelByOwner("groq", discovered)
            bundle = aiRepo.observeProviderBundles().first().first { it.provider.id == "groq" }
            assertFalse("Accepted model must NOT stay in rejectedModels", bundle.rejectedModels.any { it.modelId == "paid-custom-model" })
            assertTrue("Accepted model must appear in workingModels", bundle.workingModels.any { it.modelId == "paid-custom-model" })
            val eval = bundle.modelEvaluations["paid-custom-model"]!!
            assertEquals("Kalpesh (Owner)", eval.ownerAcceptedBy)
            assertTrue(eval.eligibleForAutoRouting)

            // Routing executes smoothly on the owner-accepted model
            val routeRes = aiRepo.executeAgentPrompt(
                com.gyama.app.core.ai.AiRequest(prompt = "Hello owner test", allowBillableExecution = false)
            )
            assertTrue("Expected routing success: $routeRes", routeRes is com.gyama.app.core.ai.AiRoutingOutcome.Success)

            // Even after subsequent transient discovery refresh, owner acceptance persists and never drops into rejectedModels
            aiRepo.discoverModelsForProvider("groq").getOrThrow()
            bundle = aiRepo.observeProviderBundles().first().first { it.provider.id == "groq" }
            assertFalse(bundle.rejectedModels.any { it.modelId == "paid-custom-model" })
            assertTrue(bundle.workingModels.any { it.modelId == "paid-custom-model" })
            assertEquals("Kalpesh (Owner)", bundle.modelEvaluations["paid-custom-model"]?.ownerAcceptedBy)
        } finally {
            db.close()
        }
    }

    @Test
    fun staticVerifierRejectsMissingRootGradleAndWrapperFiles() {
        val wsManager = FactoryWorkspaceManager(File(tempRoot, "static_missing_gradle"))
        val engine = PortableWebBuildAndTestEngine(wsManager)
        val projectDir = wsManager.workspaceDirForProject(901L, "CalcMissing")
        wsManager.writeWorkspaceFile(
            projectDir,
            "app/src/main/java/com/generated/app/MainActivity.kt",
            """
            package com.generated.app
            import android.os.Bundle
            import androidx.activity.ComponentActivity
            class MainActivity : ComponentActivity()
            """.trimIndent()
        )
        wsManager.writeWorkspaceFile(
            projectDir,
            "app/src/main/java/com/generated/app/AppStorage.kt",
            "package com.generated.app\nobject AppStorage { fun noop() {} }"
        )
        wsManager.writeWorkspaceFile(
            projectDir,
            "app/src/main/java/com/generated/app/AppLogic.kt",
            "package com.generated.app\nobject AppLogic { fun add(a: Double, b: Double) = a + b }"
        )
        wsManager.writeWorkspaceFile(
            projectDir,
            "app/build.gradle.kts",
            """
            plugins { id("com.android.application") }
            android { defaultConfig { applicationId = "com.generated.app" } }
            """.trimIndent()
        )
        wsManager.writeWorkspaceFile(
            projectDir,
            "app/src/main/AndroidManifest.xml",
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application android:label="Calc">
                    <activity android:name=".MainActivity" />
                </application>
            </manifest>
            """.trimIndent()
        )

        val report = engine.runBuildVerification(projectDir, TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN)
        assertFalse("Missing root Gradle & wrapper must fail static verifier", report.passed)
        val paths = report.diagnostics.map { it.filePath }.toSet()
        assertTrue(paths.contains("settings.gradle.kts"))
        assertTrue(paths.contains("build.gradle.kts"))
        assertTrue(paths.contains("gradle.properties"))
        assertTrue(paths.contains("gradlew"))
        assertTrue(paths.contains("gradlew.bat"))
        assertTrue(paths.contains("gradle/wrapper/gradle-wrapper.properties"))
        assertTrue(report.diagnostics.any { it.category == "MISSING_NAMESPACE" })
        assertTrue(report.diagnostics.any { it.category == "MANIFEST_EXPORTED_MISSING" })
    }

    @Test
    fun staticVerifierRejectsMissingResourcesInvalidAppIdAndCalculatorTestMismatch() {
        val wsManager = FactoryWorkspaceManager(File(tempRoot, "static_mismatch_ws"))
        val engine = PortableWebBuildAndTestEngine(wsManager)
        val projectDir = wsManager.workspaceDirForProject(902L, "CalcMismatch")
        val scaffolded = AndroidProjectScaffolder.ensureCompleteAndroidProject(
            project = ProjectEntity(name = "calculator", description = "calc", requirements = "add subtract"),
            runId = "run_mismatch",
            existingTextFiles = mapOf(
                "app/src/main/java/com/generated/app/MainActivity.kt" to
                    "package com.generated.app\nimport android.os.Bundle\nimport androidx.activity.ComponentActivity\nclass MainActivity : ComponentActivity()",
                "app/src/main/java/com/generated/app/AppStorage.kt" to
                    "package com.generated.app\nobject AppStorage { fun load() = emptyList<String>() }",
                "app/src/main/java/com/generated/app/AppLogic.kt" to
                    "package com.generated.app\nobject AppLogic { fun add(a: Double, b: Double) = a + b }",
                "app/src/test/java/com/generated/app/AppLogicTest.kt" to
                    "package com.generated.app\nimport org.junit.Test\nclass AppLogicTest { @Test fun t() { val x = Calculator.add(1.0, 2.0) } }"
            )
        )
        scaffolded.textFiles.forEach { (rel, content) -> wsManager.writeWorkspaceFile(projectDir, rel, content) }
        // Corrupt Manifest icon reference & delete generated themes.xml, plus set invalid applicationId
        wsManager.writeWorkspaceFile(
            projectDir,
            "app/src/main/AndroidManifest.xml",
            """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <application android:icon="@mipmap/missing_icon" android:theme="@style/Theme.MissingCustom">
                    <activity android:name=".MainActivity" android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
            """.trimIndent()
        )
        wsManager.writeWorkspaceFile(
            projectDir,
            "app/build.gradle.kts",
            """
            plugins { id("com.android.application") }
            android {
                namespace = "com.generated.app"
                compileSdk = 35
                defaultConfig { applicationId = "invalid_single_segment" }
            }
            """.trimIndent()
        )

        val report = engine.runBuildVerification(projectDir, TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN)
        assertFalse(report.passed)
        assertTrue(report.diagnostics.any { it.category == "MISSING_ANDROID_RESOURCE" })
        assertTrue(report.diagnostics.any { it.category == "INVALID_APPLICATION_ID" })
        assertTrue(report.diagnostics.any { it.category == "UNRESOLVED_TEST_SYMBOL" })
    }

    @Test
    fun androidNativeToolchainBlockedReturnsHonestBuildBlockedAndNeverMarksCompleted() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = calculatorMockAiHttp()
        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "calculator", description = "engineering", requirements = "unit converter")
            )
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "blocked_ws"))
            val runStore = FactoryRunStore(File(tempRoot, "blocked_runs"))
            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                BackupExporter(context),
                wsManager,
                runStore,
                androidBuildRunner = blockedToolchainBuildStub()
            )

            val run = factoryRepo.startOrResumeRun(projectId, TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN, requireFounderApproval = false)
            assertEquals(FactoryRunStatus.BUILD_BLOCKED_TOOLCHAIN, run.status)
            assertEquals(FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN, run.deliveryStatus)
            assertFalse("Toolchain blocked must not claim APK verified", run.apkReport?.verified == true)
            assertTrue("Source ZIP should still be exported honestly", run.zipDeliverablePath.isNotBlank())
            val projectAfter = db.projectDao().getProjectById(projectId)!!
            assertFalse(
                "Project must NEVER be marked COMPLETED when APK was not compiled",
                projectAfter.status == ProjectStatus.COMPLETED
            )
            exportedFilesToClean += File(run.zipDeliverablePath)
        } finally {
            db.close()
        }
    }

    @Test
    fun androidNativeGradleFailureReturnsHonestFailedAndNeverMarksCompleted() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = calculatorMockAiHttp()
        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "calculator", description = "engineering", requirements = "unit converter")
            )
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "gradle_fail_ws"))
            val runStore = FactoryRunStore(File(tempRoot, "gradle_fail_runs"))
            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                BackupExporter(context),
                wsManager,
                runStore,
                androidBuildRunner = failingGradleBuildStub()
            )

            val run = factoryRepo.startOrResumeRun(projectId, TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN, requireFounderApproval = false)
            assertEquals(FactoryRunStatus.FAILED, run.status)
            assertEquals(FactoryDeliveryStageStatus.BUILD_FAILED, run.deliveryStatus)
            assertFalse(run.gradleBuildReport?.assemblePassed == true)
            val projectAfter = db.projectDao().getProjectById(projectId)!!
            assertFalse(projectAfter.status == ProjectStatus.COMPLETED)
            if (run.zipDeliverablePath.isNotBlank()) exportedFilesToClean += File(run.zipDeliverablePath)
        } finally {
            db.close()
        }
    }

    @Test
    fun apkVerifierRejectsMissingZeroByteStaleCorruptAndMismatchedApks() {
        val dir = File(tempRoot, "apk_verifier_cases").apply { mkdirs() }
        val appId = "com.gyama.generated.calculator"
        val runId = "run_apk_valid_1"

        // 1. Missing file
        val missing = ApkVerifier.verifyApkFile(File(dir, "missing.apk"), appId, runId)
        assertFalse(missing.verified)

        // 2. Zero-byte placeholder
        val emptyApk = File(dir, "empty.apk").apply { writeBytes(ByteArray(0)) }
        val emptyRes = ApkVerifier.verifyApkFile(emptyApk, appId, runId)
        assertFalse(emptyRes.verified)
        assertTrue(emptyRes.failureReason.contains("0 bytes", ignoreCase = true))

        // 3. Corrupt non-ZIP bytes
        val corruptApk = File(dir, "corrupt.apk").apply { writeText("NOT A VALID ZIP APK") }
        assertFalse(ApkVerifier.verifyApkFile(corruptApk, appId, runId).verified)

        // 4. Stale APK from previous build timestamp
        val staleApk = File(dir, "stale.apk")
        writeSyntheticApkZip(
            target = staleApk,
            entries = mapOf(
                "AndroidManifest.xml" to buildSyntheticAxml(appId, runId, ".MainActivity"),
                "classes.dex" to byteArrayOf(0x64, 0x65, 0x78, 0x0A),
                "resources.arsc" to byteArrayOf(0x02, 0x00, 0x0C, 0x00)
            )
        )
        staleApk.setLastModified(System.currentTimeMillis() - 60_000L)
        val staleRes = ApkVerifier.verifyApkFile(
            apkFile = staleApk,
            expectedApplicationId = appId,
            expectedRunId = runId,
            minBuildStartMillis = System.currentTimeMillis()
        )
        assertFalse(staleRes.verified)
        assertTrue(staleRes.failureReason.contains("stale", ignoreCase = true))

        // 5. Wrong applicationId inside Manifest
        val wrongAppApk = File(dir, "wrong_app.apk")
        writeSyntheticApkZip(
            target = wrongAppApk,
            entries = mapOf(
                "AndroidManifest.xml" to buildSyntheticAxml("com.other.wrong", runId, ".MainActivity"),
                "classes.dex" to byteArrayOf(0x64, 0x65, 0x78, 0x0A),
                "resources.arsc" to byteArrayOf(0x02, 0x00, 0x0C, 0x00)
            )
        )
        assertFalse(ApkVerifier.verifyApkFile(wrongAppApk, appId, runId).verified)

        // 6. Wrong runId inside Manifest
        val wrongRunApk = File(dir, "wrong_run.apk")
        writeSyntheticApkZip(
            target = wrongRunApk,
            entries = mapOf(
                "AndroidManifest.xml" to buildSyntheticAxml(appId, "run_stale_999", ".MainActivity"),
                "classes.dex" to byteArrayOf(0x64, 0x65, 0x78, 0x0A),
                "resources.arsc" to byteArrayOf(0x02, 0x00, 0x0C, 0x00)
            )
        )
        val wrongRunRes = ApkVerifier.verifyApkFile(wrongRunApk, appId, runId)
        assertFalse(wrongRunRes.verified)
        assertFalse(wrongRunRes.runIdMatched)

        // 7. Missing classes.dex or resources.arsc
        val missingDexApk = File(dir, "no_dex.apk")
        writeSyntheticApkZip(
            target = missingDexApk,
            entries = mapOf(
                "AndroidManifest.xml" to buildSyntheticAxml(appId, runId, ".MainActivity"),
                "resources.arsc" to byteArrayOf(0x02, 0x00, 0x0C, 0x00)
            )
        )
        assertFalse(ApkVerifier.verifyApkFile(missingDexApk, appId, runId).verified)

        // 8. Authentic valid APK matching all checks
        val goodApk = File(dir, "app-debug.apk")
        writeSyntheticApkZip(
            target = goodApk,
            entries = mapOf(
                "AndroidManifest.xml" to buildSyntheticAxml(appId, runId, ".MainActivity"),
                "classes.dex" to byteArrayOf(0x64, 0x65, 0x78, 0x0A, 0x30, 0x33, 0x35),
                "resources.arsc" to byteArrayOf(0x02, 0x00, 0x0C, 0x00)
            )
        )
        val goodRes = ApkVerifier.verifyApkFile(goodApk, appId, runId)
        assertTrue("Expected valid APK verification to pass: ${goodRes.failureReason}", goodRes.verified)
        assertEquals(appId, goodRes.applicationId)
        assertTrue(goodRes.runIdMatched)
        assertEquals(64, goodRes.apkSha256.length)
        assertTrue(goodRes.apkSizeBytes > 0L)
    }

    @Test
    fun androidScaffolderUsesCompilerOptionsMonochromeIconsAndPinnedWrapperChecksum() {
        val output = AndroidProjectScaffolder.ensureCompleteAndroidProject(
            project = ProjectEntity(
                name = "Solar Tracker",
                description = "Track rooftop panel output",
                requirements = "Log kWh readings and alert drops"
            ),
            runId = "run_solar_42",
            existingTextFiles = mapOf(
                "app/src/main/java/MainActivity.kt" to
                    "import androidx.activity.ComponentActivity\nimport androidx.activity.compose.setContent\nclass MainActivity : ComponentActivity()"
            )
        )
        assertEquals("com.gyama.generated.solar_tracker", output.applicationId)
        val appGradle = output.textFiles["app/build.gradle.kts"]!!
        assertFalse("Deprecated kotlinOptions must NOT be generated", appGradle.contains("kotlinOptions"))
        assertTrue("Expected compilerOptions DSL", appGradle.contains("compilerOptions"))
        assertTrue("Expected JvmTarget.JVM_17", appGradle.contains("JvmTarget.JVM_17"))

        val rootGradle = output.textFiles["build.gradle.kts"]!!
        assertTrue(rootGradle.contains(AndroidProjectScaffolder.AGP_VERSION))

        val wrapperProps = output.textFiles["gradle/wrapper/gradle-wrapper.properties"]!!
        assertTrue(wrapperProps.contains("gradle-8.10.2-bin.zip"))
        assertTrue(wrapperProps.contains("distributionSha256Sum=${AndroidProjectScaffolder.GRADLE_WRAPPER_SHA256}"))

        assertTrue(output.textFiles.containsKey("app/src/main/res/mipmap-anydpi/ic_launcher.xml"))
        assertTrue(output.textFiles.containsKey("app/src/main/res/mipmap-anydpi/ic_launcher_round.xml"))
        assertFalse(output.textFiles.keys.any { it.contains("mipmap-anydpi-v26") })
        assertTrue(output.textFiles["app/src/main/res/mipmap-anydpi/ic_launcher.xml"]!!.contains("<monochrome"))
        assertTrue(output.textFiles["app/src/main/res/mipmap-anydpi/ic_launcher_round.xml"]!!.contains("<monochrome"))
    }

    @Test
    fun adbDeviceProbeNeverClaimsDeviceTestPassedWithoutOnlineDevice() {
        val runner = LocalAndroidNativeBuildRunner()
        val missingAdbApk = File(tempRoot, "no_adb_app.apk").apply { writeText("stub") }
        val (status, note) = runner.attemptAdbInstallAndLaunch(
            adbExe = File(tempRoot, "nonexistent_adb.exe").absolutePath,
            apkFile = missingAdbApk,
            applicationId = "com.gyama.generated.test",
            launchActivity = ".MainActivity"
        )
        assertEquals(FactoryDeliveryStageStatus.DEVICE_INSTALL_PENDING, status)
        assertEquals("", note)
    }

    private fun calculatorMockAiHttp(): AiHttpClient = object : AiHttpClient {
        override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
            Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

        override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
            val prompt = extractUserPrompt(jsonBody)
            return when {
                prompt.contains("Android Jetpack Compose UI") -> Result.success(
                    aiTextResponse(
                        """
                        ===FILE: app/src/main/java/com/gyama/generated/calculator/MainActivity.kt===
                        package com.gyama.generated.calculator
                        import android.os.Bundle
                        import androidx.activity.ComponentActivity
                        import androidx.activity.compose.setContent
                        class MainActivity : ComponentActivity() {
                            override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent {} }
                        }
                        ===END_FILE===
                        ===FILE: app/build.gradle.kts===
                        plugins { id("com.android.application") }
                        android { namespace = "com.gyama.generated.calculator" }
                        ===END_FILE===
                        """.trimIndent()
                    )
                )
                prompt.contains("AppStorage.kt") -> Result.success(
                    aiTextResponse(
                        """
                        ===FILE: app/src/main/java/com/gyama/generated/calculator/AppStorage.kt===
                        package com.gyama.generated.calculator
                        import java.io.File
                        object AppStorage {
                            fun save(file: File, line: String) { try { file.writeText(line) } catch (_: Exception) {} }
                            fun load(file: File): List<String> = try { file.readLines() } catch (_: Exception) { emptyList() }
                        }
                        ===END_FILE===
                        """.trimIndent()
                    )
                )
                prompt.contains("AppLogic.kt") && prompt.contains("AndroidManifest.xml") -> Result.success(
                    aiTextResponse(
                        """
                        ===FILE: app/src/main/java/com/gyama/generated/calculator/AppLogic.kt===
                        package com.gyama.generated.calculator
                        object AppLogic {
                            fun add(a: Double, b: Double): Double = a + b
                            fun convertMetersToFeet(raw: String): Result<Double> {
                                val m = raw.trim().toDoubleOrNull() ?: return Result.failure(IllegalArgumentException("Invalid"))
                                return Result.success(m * 3.28084)
                            }
                        }
                        ===END_FILE===
                        ===FILE: app/src/main/AndroidManifest.xml===
                        <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                            <application android:label="calculator">
                                <activity android:name=".MainActivity" android:exported="true" />
                            </application>
                        </manifest>
                        ===END_FILE===
                        """.trimIndent()
                    )
                )
                prompt.contains("AppLogicTest.kt") -> Result.success(
                    aiTextResponse(
                        """
                        ===FILE: app/src/test/java/com/gyama/generated/calculator/AppLogicTest.kt===
                        package com.gyama.generated.calculator
                        import org.junit.Assert.assertEquals
                        import org.junit.Test
                        class AppLogicTest {
                            @Test fun testAdd() { assertEquals(5.0, AppLogic.add(2.0, 3.0), 0.001) }
                        }
                        ===END_FILE===
                        """.trimIndent()
                    )
                )
                else -> Result.success(aiTextResponse("Native Android calculator & unit converter specification"))
            }
        }
    }

    private fun verifiedAndroidBuildStub(): AndroidNativeBuildRunner = object : AndroidNativeBuildRunner {
        override fun detectToolchain(projectDir: File?): AndroidToolchainStatus =
            AndroidToolchainStatus(available = true, javaHome = "stub-jdk", androidHome = "stub-sdk", gradleExecutable = "gradlew")

        override fun buildAndVerify(
            projectDir: File,
            expectedApplicationId: String,
            expectedRunId: String,
            skipRealBuildIfBlocked: Boolean
        ): AndroidNativeBuildResult {
            val apkOut = File(projectDir, "app/build/outputs/apk/debug/app-debug.apk").apply {
                parentFile?.mkdirs()
            }
            writeSyntheticApkZip(
                target = apkOut,
                entries = mapOf(
                    "AndroidManifest.xml" to buildSyntheticAxml(expectedApplicationId, expectedRunId, ".MainActivity"),
                    "classes.dex" to byteArrayOf(0x64, 0x65, 0x78, 0x0A, 0x30, 0x33, 0x35),
                    "resources.arsc" to byteArrayOf(0x02, 0x00, 0x0C, 0x00)
                )
            )
            val verifiedApk = ApkVerifier.verifyApkFile(apkOut, expectedApplicationId, expectedRunId)
            return AndroidNativeBuildResult(
                gradleReport = GradleBuildReport(
                    executed = true,
                    toolchainAvailable = true,
                    status = FactoryDeliveryStageStatus.GRADLE_BUILD_PASSED,
                    assembleCommand = "./gradlew assembleDebug",
                    testCommand = "./gradlew testDebugUnitTest",
                    lintCommand = "./gradlew lintDebug",
                    assemblePassed = true,
                    testPassed = true,
                    lintPassed = true,
                    unitTestTotal = 2,
                    unitTestPassed = 2,
                    unitTestFailed = 0,
                    durationMs = 150L,
                    summary = "Test-runner double assembleDebug + testDebugUnitTest + lintDebug PASSED"
                ),
                apkReport = verifiedApk
            )
        }
    }

    private fun blockedToolchainBuildStub(): AndroidNativeBuildRunner = object : AndroidNativeBuildRunner {
        override fun detectToolchain(projectDir: File?): AndroidToolchainStatus =
            AndroidToolchainStatus(
                available = false,
                missingComponents = listOf("JDK", "Android SDK"),
                summary = "Android SDK/JDK unavailable on device"
            )

        override fun buildAndVerify(
            projectDir: File,
            expectedApplicationId: String,
            expectedRunId: String,
            skipRealBuildIfBlocked: Boolean
        ): AndroidNativeBuildResult = AndroidNativeBuildResult(
            gradleReport = GradleBuildReport(
                executed = false,
                toolchainAvailable = false,
                status = FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN,
                summary = "BUILD_BLOCKED_TOOLCHAIN: Android SDK/JDK unavailable on device"
            ),
            apkReport = ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN,
                runId = expectedRunId,
                failureReason = "Toolchain missing",
                summary = "APK build skipped: BUILD_BLOCKED_TOOLCHAIN"
            )
        )
    }

    private fun failingGradleBuildStub(): AndroidNativeBuildRunner = object : AndroidNativeBuildRunner {
        override fun detectToolchain(projectDir: File?): AndroidToolchainStatus =
            AndroidToolchainStatus(available = true, javaHome = "stub-jdk", androidHome = "stub-sdk", gradleExecutable = "gradlew")

        override fun buildAndVerify(
            projectDir: File,
            expectedApplicationId: String,
            expectedRunId: String,
            skipRealBuildIfBlocked: Boolean
        ): AndroidNativeBuildResult = AndroidNativeBuildResult(
            gradleReport = GradleBuildReport(
                executed = true,
                toolchainAvailable = true,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                assembleCommand = "./gradlew assembleDebug",
                assemblePassed = false,
                summary = "Gradle assembleDebug failed: Unresolved reference"
            ),
            apkReport = ApkVerificationReport(
                verified = false,
                status = FactoryDeliveryStageStatus.BUILD_FAILED,
                runId = expectedRunId,
                failureReason = "assembleDebug failed",
                summary = "APK verification failed: assembleDebug did not succeed"
            )
        )
    }

    private fun writeSyntheticApkZip(target: File, entries: Map<String, ByteArray>) {
        target.parentFile?.mkdirs()
        ZipOutputStream(target.outputStream()).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
    }

    private fun buildSyntheticAxml(vararg strings: String): ByteArray {
        val baos = ByteArrayOutputStream()
        // Minimal AXML header (type 0x0003, headerSize 8) + ResStringPool UTF-8 chunk (type 0x0001)
        // + synthetic uses-sdk ResXMLTree_attribute entries for minSdkVersion=26 & targetSdkVersion=35
        val allStrings = strings.toList() + listOf("android.intent.action.MAIN", "android.intent.category.LAUNCHER", "minSdkVersion", "targetSdkVersion")
        val minIdx = allStrings.indexOf("minSdkVersion")
        val targetIdx = allStrings.indexOf("targetSdkVersion")
        val encoded = allStrings.map { s ->
            val utf8 = s.toByteArray(Charsets.UTF_8)
            byteArrayOf(utf8.size.coerceAtMost(127).toByte(), utf8.size.coerceAtMost(127).toByte()) + utf8 + byteArrayOf(0)
        }
        val poolOffsets = IntArray(encoded.size)
        var cursor = 0
        encoded.forEachIndexed { idx, bytes ->
            poolOffsets[idx] = cursor
            cursor += bytes.size
        }
        val stringsStart = 28 + encoded.size * 4
        val paddedStringSize = ((cursor + 3) / 4) * 4
        val poolChunkSize = stringsStart + paddedStringSize
        val sdkAttrsSize = 40 // two 20-byte ResXMLTree_attribute entries
        val totalFileSize = 8 + poolChunkSize + sdkAttrsSize

        fun writeIntLE(v: Int) {
            baos.write(v and 0xFF)
            baos.write((v ushr 8) and 0xFF)
            baos.write((v ushr 16) and 0xFF)
            baos.write((v ushr 24) and 0xFF)
        }
        fun writeShortLE(v: Int) {
            baos.write(v and 0xFF)
            baos.write((v ushr 8) and 0xFF)
        }

        // XML file header
        writeShortLE(0x0003)
        writeShortLE(0x0008)
        writeIntLE(totalFileSize)
        // ResStringPool header (28 bytes)
        writeShortLE(0x0001)
        writeShortLE(28)
        writeIntLE(poolChunkSize)
        writeIntLE(encoded.size) // stringCount
        writeIntLE(0) // styleCount
        writeIntLE(0x00000100) // UTF8_FLAG
        writeIntLE(stringsStart)
        writeIntLE(0) // stylesStart
        poolOffsets.forEach { writeIntLE(it) }
        encoded.forEach { baos.write(it) }
        repeat(paddedStringSize - cursor) { baos.write(0) }
        // Append two 20-byte ResXMLTree_attribute entries (minSdkVersion=26, targetSdkVersion=35)
        fun writeAttr(nameIdx: Int, intVal: Int) {
            writeIntLE(-1) // ns
            writeIntLE(nameIdx) // name index in ResStringPool
            writeIntLE(-1) // rawValue
            writeShortLE(8) // typedValue size
            baos.write(0) // res0
            baos.write(0x10) // TYPE_INT_DEC
            writeIntLE(intVal)
        }
        writeAttr(minIdx, 26)
        writeAttr(targetIdx, 35)
        return baos.toByteArray()
    }

    @Test
    fun founderApprovalDefaultsTrueAndBackgroundPlatformSwitchCleansContamination() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val webBundle = buildBundlePayload(
            WebBundleSpec(
                title = "Approval Calc",
                inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"number\" /><button id=\"actionBtn\" type=\"submit\">Convert</button></form>",
                storagePrefix = "approval_calc",
                appJs = """
                    function showError(m) { document.getElementById('errorBanner').textContent = m; }
                    function convertMeters(n) { return n * 3.28084; }
                    function renderOut(v) { document.getElementById('outputBox').textContent = 'ft: ' + v; }
                    document.getElementById('mainForm').addEventListener('submit', function(e) {
                      e.preventDefault();
                      const n = parseFloat(document.getElementById('primaryInput').value);
                      if (isNaN(n)) { showError('Invalid'); return; }
                      const out = convertMeters(n);
                      saveRecords([{ n, out }]);
                      renderOut(out);
                    });
                """.trimIndent(),
                testCasesJson = """[{"id":"1","name":"c1"},{"id":"2","name":"c2"},{"id":"3","name":"c3"}]""",
                runTestsAssertJs = "assert(typeof saveRecords === 'function', 'save');"
            )
        )
        val mockHttp = createDomainMockHttp(webBundle)
        val wsManager = FactoryWorkspaceManager(File(tempRoot, "phase2a_ws"))
        val runStore = FactoryRunStore(File(tempRoot, "phase2a_runs"))
        var zipToClean: File? = null

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "Phase2aApp",
                    description = "Converter",
                    requirements = "Convert meters to feet cleanly",
                    priority = ProjectPriority.HIGH
                )
            )
            // Seed manual user task & prior deliverable that MUST survive platform-switch cleanup
            db.taskDao().insertTask(
                com.gyama.app.data.local.entity.TaskEntity(
                    projectId = projectId,
                    title = "User manual note",
                    notes = "Created manually by founder",
                    status = com.gyama.app.core.domain.TaskStatus.TODO
                )
            )
            db.taskDao().insertTask(
                com.gyama.app.data.local.entity.TaskEntity(
                    projectId = projectId,
                    title = "[BACKEND] Stale Kotlin task",
                    notes = "Assigned by GYAMA Planning Agent",
                    status = com.gyama.app.core.domain.TaskStatus.TODO
                )
            )
            db.deliverableDao().insert(
                com.gyama.app.data.local.entity.DeliverableFileEntity(
                    projectId = projectId,
                    fileName = "prior_spec.md",
                    filePath = "/tmp/prior_spec.md",
                    format = "MD",
                    sizeBytes = 128L
                )
            )

            // Seed prior Android Kotlin workspace contamination
            val wsDir = wsManager.workspaceDirForProject(projectId, "Phase2aApp")
            wsManager.writeWorkspaceFile(wsDir, "app/src/main/java/com/generated/app/AppLogic.kt", "package com.generated.app")
            wsManager.writeWorkspaceFile(wsDir, "settings.gradle.kts", "rootProject.name=\"old\"")

            // 1. PortableWebBuildAndTestEngine rejects stray .kt/.kts in PORTABLE_WEB_APP
            val engine = PortableWebBuildAndTestEngine(wsManager)
            wsManager.writeWorkspaceFile(wsDir, "index.html", "<!DOCTYPE html><html><body><input id=\"x\"><button id=\"b\">Go</button><script src=\"storage.js\"></script><script src=\"app.js\"></script></body></html>")
            wsManager.writeWorkspaceFile(wsDir, "styles.css", "body { color: #fff; }")
            wsManager.writeWorkspaceFile(wsDir, "storage.js", "function l(){return [];}")
            wsManager.writeWorkspaceFile(wsDir, "app.js", "function x(){}")
            val dirtyReport = engine.runBuildVerification(wsDir, TargetRuntimePlatform.PORTABLE_WEB_APP)
            assertFalse(dirtyReport.passed)
            assertTrue(dirtyReport.diagnostics.any { it.category == "DISALLOWED_FOREIGN_FILE" && it.filePath.endsWith(".kt") })

            // 2. Seed existing paused Android run, then switch to PORTABLE_WEB_APP via prepareRunForBackgroundQueue (default requireFounderApproval = true)
            runStore.saveRun(
                FactoryProjectRun(
                    runId = "old_android_run",
                    projectId = projectId,
                    projectName = "Phase2aApp",
                    founderCommand = "Old Android",
                    targetPlatform = TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN,
                    status = FactoryRunStatus.PAUSED_QUOTA,
                    currentStageIndex = 8
                )
            )
            val factoryRepo = ProductFactoryRepository(db, aiRepo, BackupExporter(context), wsManager, runStore)
            val queued = factoryRepo.prepareRunForBackgroundQueue(
                projectId = projectId,
                targetPlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeIfPausedOrInterrupted = true
            )
            assertTrue("Background queue must default requireFounderApproval=true", queued.requireFounderApproval)
            assertEquals(TargetRuntimePlatform.PORTABLE_WEB_APP, queued.targetPlatform)
            assertFalse(queued.runId == "old_android_run")
            assertTrue("Workspace must be wiped on platform switch", wsManager.listWorkspaceFiles(wsDir).isEmpty())
            val tasksAfterWipe = db.taskDao().getTasksForProjectSnapshot(projectId)
            assertTrue("Manual user task must survive", tasksAfterWipe.any { it.title == "User manual note" })
            assertFalse("Stale factory task must be cleaned", tasksAfterWipe.any { it.title == "[BACKEND] Stale Kotlin task" })
            assertEquals(1, db.deliverableDao().observeDeliverables().first().count { it.projectId == projectId })

            // 3. Worker pauses at Stage 5 AWAITING_FOUNDER_APPROVAL & cannot be bypassed before approval
            val waitResult = AutonomousFactoryWorker.executeFactoryWork(
                repository = factoryRepo,
                projectId = projectId,
                platform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeRequested = true
            )
            assertEquals(ListenableWorker.Result.success(), waitResult)
            val awaitingRun = factoryRepo.getRunSnapshot(projectId)!!
            assertEquals(FactoryRunStatus.AWAITING_FOUNDER_APPROVAL, awaitingRun.status)

            val bypassAttempt = factoryRepo.startOrResumeRun(
                projectId = projectId,
                targetPlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeIfPausedOrInterrupted = true,
                requireFounderApproval = false
            )
            assertEquals(FactoryRunStatus.AWAITING_FOUNDER_APPROVAL, bypassAttempt.status)

            // 4. Explicit Founder approval allows completion cleanly
            factoryRepo.submitFounderApprovalDecision(projectId, FounderApprovalStatus.APPROVED, "Approved")
            val finalWorkerResult = AutonomousFactoryWorker.executeFactoryWork(
                repository = factoryRepo,
                projectId = projectId,
                platform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeRequested = true
            )
            assertEquals(ListenableWorker.Result.success(), finalWorkerResult)
            val completedRun = factoryRepo.getRunSnapshot(projectId)!!
            assertEquals(FactoryRunStatus.COMPLETED, completedRun.status)
            assertTrue(completedRun.buildReport?.passed == true)
            assertFalse(wsManager.listWorkspaceFiles(wsDir).any { it.relativePath.endsWith(".kt") || it.relativePath.endsWith(".kts") })
            zipToClean = File(completedRun.zipDeliverablePath)
        } finally {
            zipToClean?.delete()
            db.close()
        }
    }

    @Test
    fun workManagerNeverResumesQuotaPausedRunBeforeResetAndSchedulesDelayedRetryAfterActualReset() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        var aiPostCalls = 0
        val bundle = buildBundlePayload(
            WebBundleSpec(
                title = "QuotaDelayApp",
                inputMarkup = "<form id=\"mainForm\"><input id=\"primaryInput\" type=\"text\" /><button id=\"actionBtn\" type=\"submit\">Save</button></form>",
                storagePrefix = "quotadelay",
                appJs = """
                    function showError(m) { document.getElementById('errorBanner').textContent = m; }
                    let rows = loadRecords();
                    function addRecord(title) {
                      const clean = String(title || "").trim();
                      if (clean.length === 0) { showError("Please enter a title"); return false; }
                      rows.push({ title: clean });
                      saveRecords(rows);
                      renderRecords();
                      return true;
                    }
                    function renderRecords() {
                      document.getElementById('itemsList').innerHTML = rows.map(r => '<li>' + String(r.title) + '</li>').join('');
                    }
                    document.getElementById('mainForm').addEventListener('submit', function(e) {
                      e.preventDefault();
                      addRecord(document.getElementById('primaryInput').value);
                    });
                    renderRecords();
                """.trimIndent(),
                testCasesJson = """[{"id":"1","name":"t1"},{"id":"2","name":"t2"},{"id":"3","name":"t3"}]""",
                runTestsAssertJs = "assert(typeof loadRecords === 'function', 'load');"
            )
        )
        val baseMock = createDomainMockHttp(bundle)
        val countingHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                baseMock.get(url, headers)

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                aiPostCalls++
                return baseMock.postJson(url, headers, jsonBody)
            }
        }

        val scheduledDelays = mutableListOf<Long>()
        val recordingScheduler = object : FactoryWorkScheduler {
            override fun enqueueFactoryRun(
                projectId: Long,
                targetPlatform: TargetRuntimePlatform,
                resume: Boolean,
                initialDelayMillis: Long,
                requireFounderApproval: Boolean
            ) {
                scheduledDelays += initialDelayMillis
            }

            override fun cancelFactoryRun(projectId: Long) = Unit
        }

        var zipToClean: File? = null
        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(countingHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "QuotaDelayApp",
                    description = "Quota reset test",
                    requirements = "Store records locally",
                    priority = ProjectPriority.HIGH
                )
            )
            val runsDir = File(tempRoot, "quota_delay_runs")
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "quota_delay_ws"))
            val runStore = FactoryRunStore(runsDir)
            val factoryRepo = ProductFactoryRepository(db, aiRepo, BackupExporter(context), wsManager, runStore)

            val t0 = System.currentTimeMillis()
            val resetAt = t0 + 300_000L
            val pausedStages = FactoryProjectRun.defaultStages().mapIndexed { idx, s ->
                if (idx == 0) s.copy(status = StageStatus.COMPLETED, outputSummary = "Reqs done")
                else if (idx == 1) s.copy(status = StageStatus.PAUSED_QUOTA, errorDetail = "429 reset")
                else s
            }
            runStore.saveRun(
                FactoryProjectRun(
                    runId = "quota_delay_run",
                    projectId = projectId,
                    projectName = "QuotaDelayApp",
                    founderCommand = "QuotaDelayApp\nRequirements:\nStore records locally",
                    targetPlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                    status = FactoryRunStatus.PAUSED_QUOTA,
                    currentStageIndex = 1,
                    startedAtMillis = t0,
                    updatedAtMillis = t0,
                    resumeQuotaResetAtMillis = resetAt,
                    workspaceDirPath = wsManager.workspaceDirForProject(projectId, "QuotaDelayApp").absolutePath,
                    stages = pausedStages,
                    agentExecutions = FactoryProjectRun.defaultAgents(),
                    requireFounderApproval = false
                )
            )

            // 1. Trigger before resetAt -> must NOT call AI API and must reschedule with remaining delay until resetAt
            val earlyRes = AutonomousFactoryWorker.executeFactoryWork(
                repository = factoryRepo,
                projectId = projectId,
                platform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeRequested = true,
                requireFounderApproval = false,
                workScheduler = recordingScheduler,
                nowMillisProvider = { t0 + 10_000L }
            )
            assertEquals(ListenableWorker.Result.success(), earlyRes)
            assertEquals("Worker must NOT invoke AI before quota reset time", 0, aiPostCalls)
            assertEquals(1, scheduledDelays.size)
            assertEquals(290_000L, scheduledDelays.first())
            assertEquals(FactoryRunStatus.PAUSED_QUOTA, factoryRepo.getRunSnapshot(projectId)?.status)

            // Verify WorkManager request builder applies exact initialDelayMillis
            val realScheduler = WorkManagerFactoryWorkScheduler(context)
            val workReq = realScheduler.buildWorkRequest(
                projectId = projectId,
                targetPlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resume = true,
                initialDelayMillis = 290_000L,
                requireFounderApproval = false
            )
            assertEquals(290_000L, workReq.workSpec.initialDelay)

            // 2. Simulate the persisted reset timestamp having elapsed. The worker and
            // repository both use the real clock, so do not pass a future fake clock only
            // to the worker while leaving the stored reset marker in the future.
            val elapsedResetRun = factoryRepo.getRunSnapshot(projectId)!!.copy(
                resumeQuotaResetAtMillis = System.currentTimeMillis() - 1L
            )
            runStore.saveRun(elapsedResetRun)

            // After the actual recorded reset time -> resumes and completes cleanly.
            val lateRes = AutonomousFactoryWorker.executeFactoryWork(
                repository = factoryRepo,
                projectId = projectId,
                platform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeRequested = true,
                requireFounderApproval = false,
                workScheduler = recordingScheduler,
                nowMillisProvider = { System.currentTimeMillis() }
            )
            assertEquals(
                "Delayed resume failed: status=${factoryRepo.getRunSnapshot(projectId)?.status}; error=${factoryRepo.getRunSnapshot(projectId)?.lastErrorSummary}; failedTests=${factoryRepo.getRunSnapshot(projectId)?.testReport?.cases?.filter { !it.passed }}",
                ListenableWorker.Result.success(),
                lateRes
            )
            val completed = factoryRepo.getRunSnapshot(projectId)!!
            assertEquals(FactoryRunStatus.COMPLETED, completed.status)
            assertTrue(aiPostCalls > 0)
            zipToClean = File(completed.zipDeliverablePath)
        } finally {
            zipToClean?.delete()
            db.close()
        }
    }
}
