package com.gyama.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.AiHttpResponse
import com.gyama.app.core.ai.ProviderAdapterRegistry
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.export.ExportedFileResult
import com.gyama.app.core.factory.AgentRoleRegistry
import com.gyama.app.core.factory.BuildDiagnostic
import com.gyama.app.core.factory.FactoryAgentRole
import com.gyama.app.core.factory.FactoryCodeRepairEngine
import com.gyama.app.core.factory.FactoryJsonCodec
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.FactoryRunStore
import com.gyama.app.core.factory.FactoryStage
import com.gyama.app.core.factory.FactoryWorkspaceManager
import com.gyama.app.core.factory.PortableWebBuildAndTestEngine
import com.gyama.app.core.factory.StageStatus
import com.gyama.app.core.factory.StaticContractRuntimeSmokeVerifier
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.future.FreeResourceCatalog
import com.gyama.app.core.future.LiveCompanyAgentCatalog
import com.gyama.app.core.future.ModuleConnectionState
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.SecretKeyStore
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.FounderApprovalStatus
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.ResourceRegisterCategory
import com.gyama.app.data.repository.AiProviderRepository
import com.gyama.app.data.repository.ProductFactoryRepository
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.Executor
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutonomousProductFactoryTest {

    private lateinit var context: Context
    private lateinit var tempRoot: File

    private class MemorySecretStore : SecretKeyStore {
        val map = mutableMapOf<String, String>()
        override fun isAvailable(): Boolean = true
        override fun putSecret(keyId: String, secret: String) { map[keyId] = secret }
        override fun getSecret(keyId: String): String? = map[keyId]
        override fun removeSecret(keyId: String) { map.remove(keyId) }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        tempRoot = File(context.filesDir, "factory_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    private fun buildInMemoryDb(): GyamaDatabase {
        val direct = Executor(Runnable::run)
        return Room.inMemoryDatabaseBuilder(context, GyamaDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(direct)
            .setTransactionExecutor(direct)
            .build()
    }

    private suspend fun setupVerifiedFreeGroq(
        repo: AiProviderRepository
    ) {
        repo.seedBuiltInCatalogIfNeeded()
        repo.addApiKey("groq", "Test Groq Key", "gsk_factory_test_12345678", autoVerify = false).getOrThrow()
        repo.discoverModelsForProvider("groq").getOrThrow()
    }

    private fun validGeneratedCodePayload(): String = """
        ===FILE: index.html===
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>TaskFlow Pro</title>
          <link rel="stylesheet" href="styles.css" />
        </head>
        <body>
          <main class="container">
            <h1>TaskFlow Pro</h1>
            <p id="errorBanner" class="error hidden"></p>
            <form id="taskForm">
              <input id="taskInput" type="text" placeholder="Enter task..." />
              <button id="addTaskBtn" type="submit">Add Task</button>
            </form>
            <ul id="taskList"></ul>
          </main>
          <script src="storage.js"></script>
          <script src="app.js"></script>
        </body>
        </html>
        ===END_FILE===
        ===FILE: styles.css===
        body { font-family: sans-serif; background: #0d1117; color: #f0f6fc; margin: 0; padding: 24px; }
        .container { max-width: 680px; margin: 0 auto; background: #161b22; padding: 20px; border-radius: 12px; }
        .error { color: #ff7b72; font-size: 14px; }
        .hidden { display: none; }
        ===END_FILE===
        ===FILE: storage.js===
        const STORAGE_KEY = 'taskflow_items_v1';
        function loadTasks() {
          try {
            const raw = localStorage.getItem(STORAGE_KEY);
            return raw ? JSON.parse(raw) : [];
          } catch (e) {
            return [];
          }
        }
        function saveTasks(items) {
          localStorage.setItem(STORAGE_KEY, JSON.stringify(items));
        }
        ===END_FILE===
        ===FILE: app.js===
        function escapeHtml(text) {
          return String(text).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
        }
        function showError(msg) {
          const banner = document.getElementById('errorBanner');
          banner.textContent = msg;
          banner.classList.remove('hidden');
        }
        let tasks = loadTasks();
        function addTaskItem(title) {
          const clean = title.trim();
          if (clean.length === 0) {
            showError('Task title cannot be empty.');
            return;
          }
          tasks.push({ id: Date.now(), title: clean, complete: false });
          saveTasks(tasks);
          renderTasks();
        }
        function editTaskItem(id, newTitle) {
          const clean = newTitle.trim();
          if (!clean) return;
          tasks = tasks.map(t => t.id === id ? { ...t, title: clean } : t);
          saveTasks(tasks);
          renderTasks();
        }
        function toggleTaskItem(id) {
          tasks = tasks.map(t => t.id === id ? { ...t, complete: !t.complete } : t);
          saveTasks(tasks);
          renderTasks();
        }
        function deleteTaskItem(id) {
          tasks = tasks.filter(t => t.id !== id);
          saveTasks(tasks);
          renderTasks();
        }
        function renderTasks() {
          const list = document.getElementById('taskList');
          list.innerHTML = tasks.map(t => '<li>' + escapeHtml(t.title) + '</li>').join('');
        }
        document.getElementById('taskForm').addEventListener('submit', function(e) {
          e.preventDefault();
          const input = document.getElementById('taskInput');
          addTaskItem(input.value);
          input.value = '';
        });
        renderTasks();
        ===END_FILE===
        ===FILE: tests/tests.json===
        {
          "testCases": [
            { "id": "TC1", "name": "Add valid task persists locally" },
            { "id": "TC2", "name": "Empty task input triggers validation error" },
            { "id": "TC3", "name": "Edit, toggle complete, and delete update storage" }
          ]
        }
        ===END_FILE===
        ===FILE: tests/run_tests.html===
        <!DOCTYPE html>
        <html lang="en">
        <head><meta charset="UTF-8" /><title>TaskFlow Tests</title></head>
        <body>
          <h1>TaskFlow Automated Self-Tests</h1>
          <pre id="results"></pre>
          <script src="../storage.js"></script>
          <script>
            function assert(cond, msg) { if (!cond) throw new Error(msg); }
            assert(typeof loadTasks === 'function', 'loadTasks exported');
            document.getElementById('results').textContent = 'PASS';
          </script>
        </body>
        </html>
        ===END_FILE===
    """.trimIndent()

    private fun brokenMissingDomIdCodePayload(): String =
        validGeneratedCodePayload().replace(
            "document.getElementById('taskForm')",
            "document.getElementById('missingFormId')"
        )

    private fun aiTextResponse(text: String, tokens: Int = 25): AiHttpResponse {
        val body = JSONObject().apply {
            put("choices", org.json.JSONArray().put(
                JSONObject().put("message", JSONObject().put("content", text))
            ))
            put("usage", JSONObject()
                .put("prompt_tokens", 10)
                .put("completion_tokens", tokens - 10)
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

    @Test
    fun full17StageAutonomousRunProducesVerifiedWorkspaceZipDocsAndCompletedRoomState() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("===FILE: index.html===") ->
                        Result.success(aiTextResponse(validGeneratedCodePayload(), tokens = 120))
                    prompt.contains("Technical Architect") ->
                        Result.success(aiTextResponse("DOM IDs: taskForm, taskInput, addTaskBtn, taskList, errorBanner.", tokens = 40))
                    else ->
                        Result.success(aiTextResponse("Features: add, edit, complete, delete tasks with local persistence.", tokens = 30))
                }
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)

            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "TaskFlow Pro",
                    description = "Offline task manager web app",
                    requirements = "Add, edit, complete, delete tasks with local storage",
                    priority = ProjectPriority.HIGH
                )
            )

            val workspaceManager = FactoryWorkspaceManager(File(tempRoot, "workspaces"))
            val runStore = FactoryRunStore(File(tempRoot, "runs"))
            val exporter = BackupExporter(context)
            val factoryRepo = ProductFactoryRepository(db, aiRepo, exporter, workspaceManager, runStore)

            val completedRun = factoryRepo.startOrResumeRun(
                projectId = projectId,
                targetPlatform = TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION,
                requireFounderApproval = false
            )

            assertEquals(FactoryRunStatus.COMPLETED, completedRun.status)
            assertNotNull(completedRun.buildReport)
            assertTrue(completedRun.buildReport!!.passed)
            assertTrue(completedRun.buildReport!!.nativeToolchainStatus.contains("EXTERNAL_TOOLCHAIN_REQUIRED_ON_ANDROID"))
            assertNotNull(completedRun.testReport)
            assertTrue(completedRun.testReport!!.passed)
            assertEquals(8, completedRun.testReport!!.totalTests)
            assertEquals(8, completedRun.testReport!!.passedTests)
            assertNotNull(completedRun.securityReport)
            assertTrue(completedRun.securityReport!!.passed)
            assertEquals(0, completedRun.securityReport!!.blockedSecretsCount)
            assertTrue(completedRun.securityReport!!.pathTraversalBlocked)
            assertEquals(0.0, completedRun.estimatedCostUsd, 0.0001)

            // Verify all 17 stages either COMPLETED or SKIPPED (no PENDING/FAILED)
            assertEquals(17, completedRun.stages.size)
            assertTrue(completedRun.stages.none { it.status == StageStatus.PENDING || it.status == StageStatus.FAILED })

            // Verify real ZIP created & contains code + documentation
            val zipFile = File(completedRun.zipDeliverablePath)
            assertTrue(zipFile.exists())
            assertTrue(completedRun.zipSizeBytes > 0L)
            val zipEntries = mutableSetOf<String>()
            ZipInputStream(FileInputStream(zipFile)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    zipEntries += entry.name
                    entry = zis.nextEntry
                }
            }
            assertTrue(zipEntries.contains("index.html"))
            assertTrue(zipEntries.contains("app.js"))
            assertTrue(zipEntries.contains("storage.js"))
            assertTrue(zipEntries.contains("docs/README.md"))
            assertTrue(zipEntries.contains("docs/USER_GUIDE.md"))
            assertTrue(zipEntries.contains("docs/BUILD_TEST_REPORT.md"))

            // Verify Room deliverables, tasks & project status synced honestly
            val updatedProject = db.projectDao().getProjectById(projectId)!!
            assertEquals(ProjectStatus.COMPLETED, updatedProject.status)
            val tasks = db.taskDao().getTasksForProjectSnapshot(projectId)
            assertTrue("Expected > 6 dynamic Room tasks, found ${tasks.size}", tasks.size > 6)
            assertTrue(tasks.all { it.status == TaskStatus.DONE })
            val deliverables = db.deliverableDao().observeDeliverables().first()
            assertTrue(deliverables.any { it.projectId == projectId && it.format == "ZIP" })

            // Verify LiveCompanyAgentCatalog reflects connected AI across all 15 specialists
            val liveModules = LiveCompanyAgentCatalog.resolveModules(hasReadyAiProvider = true)
            assertEquals(15, liveModules.size)
            assertEquals(ModuleConnectionState.CONNECTED, liveModules.first { it.id == "frontend_agent" }.state)
            assertEquals(ModuleConnectionState.LOCAL_ONLY, liveModules.first { it.id == "qa_agent" }.state)
        } finally {
            db.close()
        }
    }

    @Test
    fun realBuildErrorTriggersErrorDetectionTargetedFixRetestAndKnowledgePromotion() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        var repairCalled = false
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("Autonomous Bug-Fixing Engineer") -> {
                        repairCalled = true
                        assertTrue(prompt.contains("DOM_ID_MISSING"))
                        assertTrue(prompt.contains("missingFormId"))
                        // Return repaired app.js ONLY matching index.html's #taskForm
                        val fixedAppJs = validGeneratedCodePayload()
                            .substringAfter("===FILE: app.js===")
                            .substringBefore("===END_FILE===")
                            .trim()
                        Result.success(aiTextResponse("===FILE: app.js===\n$fixedAppJs\n===END_FILE===", tokens = 45))
                    }
                    prompt.contains("===FILE: index.html===") ->
                        Result.success(aiTextResponse(brokenMissingDomIdCodePayload(), tokens = 100))
                    else ->
                        Result.success(aiTextResponse("Specs & architecture for task CRUD app.", tokens = 25))
                }
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)

            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "Repairable Task App",
                    description = "Task list",
                    requirements = "Add, edit, complete, delete tasks locally"
                )
            )

            val workspaceManager = FactoryWorkspaceManager(File(tempRoot, "workspaces"))
            val runStore = FactoryRunStore(File(tempRoot, "runs"))
            val factoryRepo = ProductFactoryRepository(db, aiRepo, BackupExporter(context), workspaceManager, runStore)

            val run = factoryRepo.startOrResumeRun(projectId, requireFounderApproval = false)

            assertTrue(repairCalled)
            assertEquals(FactoryRunStatus.COMPLETED, run.status)
            assertEquals(1, run.fixAttemptsCount)
            assertEquals(1, run.recoveryHistory.size)
            assertEquals("VERIFIED_FIX", run.recoveryHistory.first().outcome)
            assertEquals("DOM_ID_MISSING", run.recoveryHistory.first().errorCategory)
            assertEquals(StageStatus.COMPLETED, run.stages.first { it.stage == FactoryStage.ERROR_DETECTION }.status)
            assertEquals(StageStatus.COMPLETED, run.stages.first { it.stage == FactoryStage.AUTOMATIC_BUG_FIXING }.status)
            assertEquals(StageStatus.COMPLETED, run.stages.first { it.stage == FactoryStage.RETESTING }.status)

            // OperationalKnowledge should record recoverySucceeded = true ONLY because RETESTING passed
            val knowledge = db.operationalKnowledgeDao().getKnowledgeSnapshot()
            assertTrue(knowledge.any { it.errorCategory == "DOM_ID_MISSING" && it.recoverySucceeded == true })
        } finally {
            db.close()
        }
    }

    @Test
    fun repeatedUnfixedErrorsExhaustMaxAttemptsAvoidRepeatAndNeverPromoteFailedFix() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val repairPrompts = mutableListOf<String>()
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("Autonomous Bug-Fixing Engineer") -> {
                        repairPrompts += prompt
                        // Keep returning broken app.js to force failure & max retry exhaustion
                        val stillBroken = brokenMissingDomIdCodePayload()
                            .substringAfter("===FILE: app.js===")
                            .substringBefore("===END_FILE===")
                            .trim()
                        Result.success(aiTextResponse("===FILE: app.js===\n$stillBroken\n===END_FILE===", tokens = 30))
                    }
                    prompt.contains("===FILE: index.html===") ->
                        Result.success(aiTextResponse(brokenMissingDomIdCodePayload(), tokens = 80))
                    else ->
                        Result.success(aiTextResponse("Specs & architecture.", tokens = 20))
                }
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)

            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "Unfixed App", description = "Test", requirements = "Add, delete tasks locally")
            )

            val runStore = FactoryRunStore(File(tempRoot, "runs"))
            val factoryRepo = ProductFactoryRepository(
                db, aiRepo, BackupExporter(context),
                FactoryWorkspaceManager(File(tempRoot, "workspaces")), runStore
            )

            val run = factoryRepo.startOrResumeRun(projectId, requireFounderApproval = false)

            assertEquals(FactoryRunStatus.FAILED, run.status)
            assertEquals(ProductFactoryRepository.MAX_FIX_ATTEMPTS, run.fixAttemptsCount)
            assertEquals(ProductFactoryRepository.MAX_FIX_ATTEMPTS, repairPrompts.size)
            assertTrue(repairPrompts[1].contains("DO NOT REPEAT FAILED APPROACH"))
            assertTrue(run.recoveryHistory.all { it.outcome == "FAILED" })
            assertEquals(ProjectStatus.ON_HOLD, db.projectDao().getProjectById(projectId)!!.status)
            val knowledge = db.operationalKnowledgeDao().getKnowledgeSnapshot()
            assertFalse(knowledge.any { it.recoverySucceeded == true })
            assertTrue(knowledge.any { it.recoverySucceeded == false })
        } finally {
            db.close()
        }
    }

    @Test
    fun quota429PausesWithoutPaidFallbackAndResumesCleanlyFromExactStage() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        var simulate429 = false
        var openAiCalls = 0
        var reqUnderstandCalls = 0

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                if (url.contains("openai.com")) {
                    openAiCalls++
                    return Result.failure(AssertionError("Unauthorized paid OpenAI must NEVER be called!"))
                }
                val prompt = extractUserPrompt(jsonBody)
                if (prompt.contains("Technical Architect") && simulate429) {
                    return Result.success(
                        AiHttpResponse(
                            429,
                            """{"error":{"message":"Quota exceeded"}}""",
                            headers = mapOf("retry-after" to "1")
                        )
                    )
                }
                if (prompt.contains("Analyze this founder request")) {
                    reqUnderstandCalls++
                    simulate429 = true // Succeed Stage 2, trigger 429 on Stage 4
                }
                return when {
                    prompt.contains("===FILE: index.html===") ->
                        Result.success(aiTextResponse(validGeneratedCodePayload(), tokens = 100))
                    prompt.contains("Technical Architect") ->
                        Result.success(aiTextResponse("DOM IDs: taskForm, taskInput, taskList, errorBanner", tokens = 30))
                    else ->
                        Result.success(aiTextResponse("Add, edit, complete, delete tasks locally.", tokens = 25))
                }
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            // Add unapproved paid OpenAI key — must never be used as fallback
            aiRepo.addApiKey("openai", "Paid Key", "sk-proj-paid_factory_1234", autoVerify = false)
            aiRepo.discoverModelsForProvider("openai")

            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "Resumable App", description = "Task app", requirements = "Add, edit, complete, delete tasks")
            )

            val runStore = FactoryRunStore(File(tempRoot, "runs"))
            val factoryRepo = ProductFactoryRepository(
                db, aiRepo, BackupExporter(context),
                FactoryWorkspaceManager(File(tempRoot, "workspaces")), runStore
            )

            val pausedRun = factoryRepo.startOrResumeRun(projectId, requireFounderApproval = false)
            assertEquals(FactoryRunStatus.PAUSED_QUOTA, pausedRun.status)
            assertEquals(0, openAiCalls)
            assertEquals(1, reqUnderstandCalls)
            assertEquals(StageStatus.COMPLETED, pausedRun.stages.first { it.stage == FactoryStage.REQUIREMENT_UNDERSTANDING }.status)
            assertEquals(StageStatus.PAUSED_QUOTA, pausedRun.stages.first { it.stage == FactoryStage.TECHNICAL_ARCHITECTURE }.status)
            assertNotNull(pausedRun.resumeQuotaResetAtMillis)

            // Simulate cooldown period expiring -> resume cleanly from exact paused stage
            simulate429 = false
            val groqUsages = db.aiQuotaUsageDao().getQuotaUsageForProvider("groq")
            groqUsages.forEach {
                db.aiQuotaUsageDao().upsertUsage(it.copy(cooldownUntilMillis = 1L, resetAtMillis = 1L))
            }
            // Expire the provider-level reset marker as well as the per-model cooldown.
            db.aiProviderDao().getProviderById("groq")?.let { provider ->
                db.aiProviderDao().upsertProvider(provider.copy(quotaResetAt = 1L))
            }

            val resumedRun = factoryRepo.startOrResumeRun(projectId, resumeIfPausedOrInterrupted = true, requireFounderApproval = false)
            assertEquals(
                "Resume diagnostics: error=${resumedRun.lastErrorSummary}; failedStage=${resumedRun.stages.firstOrNull { it.status == StageStatus.FAILED }?.stage}; provider=${db.aiProviderDao().getProviderById("groq")}; models=${db.aiModelDao().getModelsForProvider("groq")}; usage=${db.aiQuotaUsageDao().getQuotaUsageForProvider("groq")}",
                FactoryRunStatus.COMPLETED,
                resumedRun.status
            )
            assertEquals(1, reqUnderstandCalls) // Must NOT re-run Stage 2 on resume
            assertEquals(0, openAiCalls)
        } finally {
            db.close()
        }
    }

    @Test
    fun processRestartRecoversInterruptedRunAndSecurityGateBlocksLeaksAndTraversal() = runTest {
        val runsDir = File(tempRoot, "restart_runs").apply { mkdirs() }
        val wsDir = File(tempRoot, "restart_ws").apply { mkdirs() }
        val wsManager = FactoryWorkspaceManager(wsDir)

        // 1. Simulate a run left RUNNING on disk before app restart
        val inProgressRun = FactoryProjectRun(
            runId = "run_crash_1",
            projectId = 77L,
            projectName = "Crashed App",
            founderCommand = "Build offline tracker",
            status = FactoryRunStatus.RUNNING,
            currentStageIndex = FactoryStage.BUILD_AND_EXECUTION.order - 1
        )
        File(runsDir, "project_77.json").writeText(FactoryJsonCodec.encodeRun(inProgressRun))

        // Re-instantiate store -> automatically transitions RUNNING -> INTERRUPTED
        val recoveredStore = FactoryRunStore(runsDir)
        val recovered = recoveredStore.getRunSnapshot(77L)
        assertNotNull(recovered)
        assertEquals(FactoryRunStatus.INTERRUPTED, recovered!!.status)

        val summary = FactoryRunStore.computeDashboardSummary(recoveredStore.runsFlow.value.values)
        assertEquals(1, summary.totalRuns)
        assertEquals(1, summary.interruptedRuns)

        // 2. Security & Path Traversal Verification
        val projectWs = wsManager.workspaceDirForProject(77L, "Crashed App")
        assertTrue(wsManager.resolveSafePath(projectWs, "../outside.txt").isFailure)
        assertTrue(wsManager.resolveSafePath(projectWs, "/etc/passwd").isFailure)

        val leakedWrite = wsManager.writeWorkspaceFile(projectWs, "app.js", "const key = 'AIzaSyTestLeakedSecret1234567890';")
        assertTrue(leakedWrite.isFailure)

        // Force secret directly onto disk -> Security scanner AND ZIP packager must block it
        File(projectWs, "leaked.js").writeText("const token = 'AIzaSyPlantedSecret9999999999';")
        val engine = PortableWebBuildAndTestEngine(wsManager)
        val secReport = engine.runSecurityAndQualityScan(projectWs)
        assertFalse(secReport.passed)
        assertTrue(secReport.blockedSecretsCount >= 1)
        assertTrue(secReport.pathTraversalBlocked)
        assertTrue(wsManager.createVerifiedZipBytes(projectWs).isFailure)
    }

    @Test
    fun zipExportCreatesMissingDestinationDirPhysicalFileAndZeroTempLeftovers() {
        val exportsDir = File(context.filesDir, "exports")
        exportsDir.deleteRecursively()
        assertFalse(exportsDir.exists())

        val wsManager = FactoryWorkspaceManager(File(tempRoot, "zip_ws"))
        val ws = wsManager.workspaceDirForProject(101L, "ZipDirApp")
        wsManager.writeWorkspaceFile(ws, "index.html", "<html><body>Hi</body></html>").getOrThrow()
        wsManager.writeWorkspaceFile(ws, "app.js", "console.log('ok');").getOrThrow()
        wsManager.writeWorkspaceFile(ws, "storage.js", "function load(){return [];}").getOrThrow()
        wsManager.writeWorkspaceFile(ws, "docs/README.md", "# Readme").getOrThrow()
        wsManager.writeWorkspaceFile(ws, "docs/USER_GUIDE.md", "# Guide").getOrThrow()
        wsManager.writeWorkspaceFile(ws, "docs/BUILD_TEST_REPORT.md", "# Report").getOrThrow()

        val zipBytes = wsManager.createVerifiedZipBytes(ws).getOrThrow()
        val exporter = BackupExporter(context)
        var exportedFile: File? = null
        try {
            val result = exporter.exportZipBytes(
                desiredFileName = "zip_dir_test_101_product.zip",
                zipBytes = zipBytes,
                requiredEntries = ProductFactoryRepository.REQUIRED_DELIVERY_ZIP_ENTRIES
            )
            exportedFile = File(result.absolutePath)
            assertFalse(result.absolutePath.startsWith("content://"))
            assertTrue(exportsDir.exists() && exportsDir.isDirectory)
            assertTrue(exportedFile.exists() && exportedFile.isFile)
            assertTrue(result.sizeBytes > 0L)
            assertEquals(exportedFile.length(), result.sizeBytes)
            assertTrue(exportsDir.listFiles()?.none { it.name.endsWith(".tmp") } ?: true)
            assertTrue(
                FactoryWorkspaceManager.validateZipFile(
                    exportedFile,
                    ProductFactoryRepository.REQUIRED_DELIVERY_ZIP_ENTRIES
                ).isSuccess
            )
        } finally {
            exportedFile?.delete()
        }
    }

    @Test
    fun zipExportAndDeliveryRejectEmptyCorruptAndIncompleteZips() = runTest {
        val exportsDir = File(context.filesDir, "exports")
        val exporter = BackupExporter(context)

        // Direct BackupExporter guards: empty, non-ZIP, truncated, and missing required entries
        assertTrue(runCatching { exporter.exportZipBytes("empty_case.zip", ByteArray(0)) }.isFailure)
        assertTrue(runCatching { exporter.exportZipBytes("corrupt_case.zip", "NOT_A_ZIP_ARCHIVE".toByteArray()) }.isFailure)

        val incompleteZipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("index.html"))
                zos.write("<html></html>".toByteArray())
                zos.closeEntry()
            }
        }.toByteArray()
        assertTrue(
            runCatching {
                exporter.exportZipBytes(
                    desiredFileName = "incomplete_case.zip",
                    zipBytes = incompleteZipBytes,
                    requiredEntries = ProductFactoryRepository.REQUIRED_DELIVERY_ZIP_ENTRIES
                )
            }.isFailure
        )
        assertTrue(
            exportsDir.listFiles()?.none {
                it.name.contains("empty_case") || it.name.contains("corrupt_case") || it.name.contains("incomplete_case")
            } ?: true
        )

        // End-to-end ProductFactoryRepository check when exporter returns a non-existent/content URI path
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("===FILE: index.html===") ->
                        Result.success(aiTextResponse(validGeneratedCodePayload(), tokens = 100))
                    else ->
                        Result.success(aiTextResponse("Add, edit, complete, delete tasks locally.", tokens = 25))
                }
            }
        }
        val fakeContentExporter = object : BackupExporter(context) {
            override fun exportZipBytes(
                desiredFileName: String,
                zipBytes: ByteArray,
                requiredEntries: Set<String>
            ): ExportedFileResult = ExportedFileResult(
                fileName = desiredFileName,
                absolutePath = "content://media/external/downloads/9999",
                format = "ZIP",
                sizeBytes = zipBytes.size.toLong(),
                savedToDownloads = true
            )
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "ContentUriRejectApp", description = "Test", requirements = "Add, delete tasks locally")
            )
            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                fakeContentExporter,
                FactoryWorkspaceManager(File(tempRoot, "workspaces")),
                FactoryRunStore(File(tempRoot, "runs"))
            )
            val failedRun = factoryRepo.startOrResumeRun(projectId, requireFounderApproval = false)
            assertEquals(FactoryRunStatus.FAILED, failedRun.status)
            assertEquals(
                StageStatus.FAILED,
                failedRun.stages.first { it.stage == FactoryStage.ZIP_AND_DOCUMENTATION_DELIVERY }.status
            )
            assertTrue(failedRun.zipDeliverablePath.isBlank())
            assertEquals(ProjectStatus.ON_HOLD, db.projectDao().getProjectById(projectId)!!.status)
            assertTrue(db.deliverableDao().observeDeliverables().first().none { it.projectId == projectId && it.format == "ZIP" })
        } finally {
            db.close()
        }
    }

    @Test
    fun deliveryFailsCleanlyOnExportFailureAndBlockedDestinationDirectory() = runTest {
        // 1. Blocked destination directory (a regular file occupying filesDir/exports)
        val exportsFile = File(context.filesDir, "exports")
        exportsFile.deleteRecursively()
        exportsFile.writeText("blocking-file")
        try {
            val blockedExporter = BackupExporter(context)
            assertTrue(runCatching { blockedExporter.exportZipBytes("blocked.zip", byteArrayOf(1, 2, 3)) }.isFailure)
        } finally {
            exportsFile.deleteRecursively()
        }

        // 2. Exporter exception during Stage 17 -> FAILED run, ON_HOLD project, zero Room deliverables
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("===FILE: index.html===") ->
                        Result.success(aiTextResponse(validGeneratedCodePayload(), tokens = 100))
                    else ->
                        Result.success(aiTextResponse("Add, edit, complete, delete tasks locally.", tokens = 25))
                }
            }
        }
        val throwingExporter = object : BackupExporter(context) {
            override fun exportZipBytes(
                desiredFileName: String,
                zipBytes: ByteArray,
                requiredEntries: Set<String>
            ): ExportedFileResult {
                throw IllegalStateException("Simulated disk write failure")
            }
        }

        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "ExportFailApp", description = "Test", requirements = "Add, delete tasks locally")
            )
            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                throwingExporter,
                FactoryWorkspaceManager(File(tempRoot, "workspaces")),
                FactoryRunStore(File(tempRoot, "runs"))
            )
            val failedRun = factoryRepo.startOrResumeRun(projectId, requireFounderApproval = false)
            assertEquals(FactoryRunStatus.FAILED, failedRun.status)
            assertEquals(
                StageStatus.FAILED,
                failedRun.stages.first { it.stage == FactoryStage.ZIP_AND_DOCUMENTATION_DELIVERY }.status
            )
            assertTrue(failedRun.lastErrorSummary.contains("Simulated disk write failure"))
            assertTrue(failedRun.zipDeliverablePath.isBlank())
            assertEquals(0L, failedRun.zipSizeBytes)
            assertEquals(ProjectStatus.ON_HOLD, db.projectDao().getProjectById(projectId)!!.status)
            assertTrue(db.deliverableDao().observeDeliverables().first().none { it.projectId == projectId && it.format == "ZIP" })
        } finally {
            db.close()
        }
    }

    @Test
    fun zipPathMatchesRoomDeliverableSurvivesWorkspaceCleanupAndWorksAfterResume() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> =
                Result.success(aiTextResponse("unused", tokens = 10))
        }

        var exportedZipToDelete: File? = null
        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)

            val projectId = db.projectDao().insertProject(
                ProjectEntity(name = "ResumeZipApp", description = "Task app", requirements = "Add, delete tasks locally")
            )
            val workspaceManager = FactoryWorkspaceManager(File(tempRoot, "workspaces"))
            val runStore = FactoryRunStore(File(tempRoot, "runs"))
            val wsDir = workspaceManager.workspaceDirForProject(projectId, "ResumeZipApp")

            workspaceManager.writeWorkspaceFile(wsDir, "index.html", "<!DOCTYPE html><html><body><h1>Resume</h1></body></html>").getOrThrow()
            workspaceManager.writeWorkspaceFile(wsDir, "app.js", "console.log('ready');").getOrThrow()
            workspaceManager.writeWorkspaceFile(wsDir, "storage.js", "function loadTasks(){return [];}").getOrThrow()
            workspaceManager.writeWorkspaceFile(wsDir, "docs/README.md", "# ResumeZipApp").getOrThrow()
            workspaceManager.writeWorkspaceFile(wsDir, "docs/USER_GUIDE.md", "# User Guide").getOrThrow()
            workspaceManager.writeWorkspaceFile(wsDir, "docs/BUILD_TEST_REPORT.md", "# Build Report").getOrThrow()

            val interruptedRun = FactoryProjectRun(
                runId = "resume_zip_run",
                projectId = projectId,
                projectName = "ResumeZipApp",
                founderCommand = "Build ResumeZipApp",
                status = FactoryRunStatus.INTERRUPTED,
                currentStageIndex = FactoryStage.ZIP_AND_DOCUMENTATION_DELIVERY.order - 1,
                workspaceDirPath = wsDir.absolutePath,
                artifacts = workspaceManager.listWorkspaceFiles(wsDir)
            )
            runStore.saveRun(interruptedRun)

            val factoryRepo = ProductFactoryRepository(db, aiRepo, BackupExporter(context), workspaceManager, runStore)
            val resumedRun = factoryRepo.startOrResumeRun(projectId, resumeIfPausedOrInterrupted = true)

            assertEquals(FactoryRunStatus.COMPLETED, resumedRun.status)
            val zipFile = File(resumedRun.zipDeliverablePath)
            exportedZipToDelete = zipFile
            assertFalse(resumedRun.zipDeliverablePath.startsWith("content://"))
            assertTrue(zipFile.exists() && zipFile.isFile)
            assertEquals(zipFile.length(), resumedRun.zipSizeBytes)

            val zipDeliverables = db.deliverableDao().observeDeliverables().first()
                .filter { it.projectId == projectId && it.format == "ZIP" }
            assertEquals(1, zipDeliverables.size)
            assertEquals(resumedRun.zipDeliverablePath, zipDeliverables.first().filePath)
            assertEquals(resumedRun.zipFileName, zipDeliverables.first().fileName)
            assertEquals(zipFile.length(), zipDeliverables.first().sizeBytes)

            // Deleting temporary workspace must keep the delivered physical ZIP intact & valid
            workspaceManager.deleteWorkspaceForProject(projectId)
            assertFalse(wsDir.exists())
            assertTrue(zipFile.exists())
            assertTrue(
                workspaceManager.validatePhysicalZipFile(
                    zipFile,
                    ProductFactoryRepository.REQUIRED_DELIVERY_ZIP_ENTRIES
                ).isSuccess
            )
        } finally {
            exportedZipToDelete?.delete()
            db.close()
        }
    }

    @Test
    fun jsVerifierAllowsValidRegexLiteralsAndTemplateInterpolationExpressions() {
        val wsManager = FactoryWorkspaceManager(File(tempRoot, "js_regex_ws"))
        val ws = wsManager.workspaceDirForProject(202L, "RegexTemplateApp")
        wsManager.writeWorkspaceFile(
            ws,
            "index.html",
            "<!DOCTYPE html><html><head><link rel=\"stylesheet\" href=\"styles.css\"></head><body><input id=\"valInput\" /><button id=\"calcBtn\">Calc</button><div id=\"out\"></div><script src=\"storage.js\"></script><script src=\"app.js\"></script></body></html>"
        ).getOrThrow()
        wsManager.writeWorkspaceFile(ws, "styles.css", "body { background: #111; color: #eee; padding: 16px; margin: 0; font-family: sans-serif; }").getOrThrow()
        wsManager.writeWorkspaceFile(
            ws,
            "storage.js",
            "function loadHistory(){ try { return JSON.parse(localStorage.getItem('h') || '[]'); } catch (e) { return []; } } function saveHistory(v){ localStorage.setItem('h', JSON.stringify(v)); }"
        ).getOrThrow()
        wsManager.writeWorkspaceFile(
            ws,
            "app.js",
            """
            function escapeHtml(text) {
              return String(text).replace(/[&<>"']/g, function(ch) {
                const map = { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' };
                return map[ch] || ch;
              });
            }
            function renderEntry(label, value) {
              const sanitized = String(value).replace(/[^0-9.-]/g, '');
              return `<div class="row">${'$'}{escapeHtml(label + ' [m]')}: ${'$'}{escapeHtml(sanitized)}</div>`;
            }
            document.getElementById('calcBtn').addEventListener('click', function() {
              const raw = document.getElementById('valInput').value;
              document.getElementById('out').innerHTML = renderEntry('Result', raw);
            });
            """.trimIndent()
        ).getOrThrow()

        val engine = PortableWebBuildAndTestEngine(wsManager)
        val report = engine.runBuildVerification(ws, TargetRuntimePlatform.PORTABLE_WEB_APP)
        assertTrue(
            "Expected zero JS diagnostics, got: ${report.diagnostics.joinToString { "${it.filePath}:${it.lineNumber} ${it.message}" }}",
            report.passed
        )
        assertEquals(0, report.diagnostics.size)
    }

    @Test
    fun repairEngineExtractsMarkdownFencedFallbackBlocksAndMissingTargetFiles() {
        val markdownOnlyResponse = """
            Here is the repaired file:
            ### app.js
            ```javascript
            function escapeHtml(t) { return String(t); }
            ```

            **`tests/run_tests.html`**
            ```html
            <!DOCTYPE html><html><body><pre id="results">PASS</pre></body></html>
            ```
        """.trimIndent()
        val extracted = FactoryCodeRepairEngine.extractMarkedFiles(markdownOnlyResponse)
        assertEquals(2, extracted.size)
        assertTrue(extracted["app.js"]!!.contains("function escapeHtml"))
        assertTrue(extracted["tests/run_tests.html"]!!.contains("PASS"))

        val singleBlockResponse = """
            ```js
            function loadAll() { return []; }
            ```
        """.trimIndent()
        val singleExtracted = FactoryCodeRepairEngine.extractMarkedFiles(
            singleBlockResponse,
            expectedFiles = listOf("storage.js")
        )
        assertEquals(1, singleExtracted.size)
        assertTrue(singleExtracted["storage.js"]!!.contains("loadAll"))
    }

    @Test
    fun multiTeamSpecialistPipelineCompletesNonCrudCivilEngineeringUnitConverterEndToEnd() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        var frontendTeamCalls = 0
        var databaseTeamCalls = 0
        var backendTeamCalls = 0
        var qaTeamCalls = 0

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"openai/gpt-oss-120b","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("Frontend Specialist Team") -> {
                        frontendTeamCalls++
                        val fePayload = """
                            ===FILE: index.html===
                            <!DOCTYPE html>
                            <html lang="en">
                            <head>
                              <meta charset="UTF-8" />
                              <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                              <title>Civil Engineering Unit Converter</title>
                              <link rel="stylesheet" href="styles.css" />
                            </head>
                            <body>
                              <main class="container">
                                <h1>Civil Engineering Unit Converter Calculator</h1>
                                <p id="errorBanner" class="error hidden"></p>
                                <form id="converterForm">
                                  <select id="categorySelect"><option value="length">Length</option><option value="stress">Stress</option></select>
                                  <input id="valueInput" type="number" step="any" placeholder="Enter value" />
                                  <select id="fromUnit"><option value="m">Meter (m)</option><option value="ft">Foot (ft)</option></select>
                                  <select id="toUnit"><option value="ft">Foot (ft)</option><option value="m">Meter (m)</option></select>
                                  <button id="convertBtn" type="submit">Convert</button>
                                </form>
                                <div id="resultOutput"></div>
                                <ul id="historyList"></ul>
                              </main>
                              <script src="storage.js"></script>
                              <script src="app.js"></script>
                            </body>
                            </html>
                            ===END_FILE===
                            ===FILE: styles.css===
                            body { font-family: system-ui, sans-serif; background: #0d1117; color: #f0f6fc; margin: 0; padding: 24px; }
                            .container { max-width: 720px; margin: 0 auto; background: #161b22; padding: 20px; border-radius: 12px; }
                            .error { color: #ff7b72; font-size: 14px; }
                            .hidden { display: none; }
                            ===END_FILE===
                        """.trimIndent()
                        Result.success(aiTextResponse(fePayload, tokens = 70))
                    }
                    prompt.contains("Database & Persistence Specialist Team") -> {
                        databaseTeamCalls++
                        val dbPayload = """
                            ===FILE: storage.js===
                            const CONV_KEY = 'civil_unit_converter_history_v1';
                            function loadConversions() {
                              try {
                                const raw = localStorage.getItem(CONV_KEY);
                                return raw ? JSON.parse(raw) : [];
                              } catch (e) {
                                return [];
                              }
                            }
                            function saveConversions(entries) {
                              localStorage.setItem(CONV_KEY, JSON.stringify(entries));
                            }
                            ===END_FILE===
                        """.trimIndent()
                        Result.success(aiTextResponse(dbPayload, tokens = 40))
                    }
                    prompt.contains("Backend & Domain Logic Specialist Team") -> {
                        backendTeamCalls++
                        // Contract check: exact HTML DOM IDs & storage.js signatures injected into Backend team prompt
                        assertTrue(prompt.contains("converterForm"))
                        assertTrue(prompt.contains("valueInput"))
                        assertTrue(prompt.contains("loadConversions()"))
                        val bePayload = """
                            ===FILE: app.js===
                            const UNIT_FACTORS = { m: 1, ft: 0.3048, mpa: 1e6, psi: 6894.757 };
                            function escapeHtml(text) {
                              return String(text).replace(/[&<>"']/g, function(ch) {
                                return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[ch];
                              });
                            }
                            function convertCivilUnits(val, fromU, toU) {
                              const base = val * (UNIT_FACTORS[fromU] || 1);
                              return base / (UNIT_FACTORS[toU] || 1);
                            }
                            function showError(msg) {
                              const banner = document.getElementById('errorBanner');
                              banner.textContent = msg;
                              banner.classList.remove('hidden');
                            }
                            function renderHistory(items) {
                              const list = document.getElementById('historyList');
                              list.innerHTML = items.map(item => `<li>${'$'}{escapeHtml(item.summary)}</li>`).join('');
                            }
                            let historyItems = loadConversions();
                            document.getElementById('converterForm').addEventListener('submit', function(e) {
                              e.preventDefault();
                              const raw = document.getElementById('valueInput').value.replace(/[^0-9.-]/g, '');
                              const num = parseFloat(raw);
                              if (!raw || isNaN(num) || !Number.isFinite(num)) {
                                showError('Enter a valid engineering numeric value.');
                                return;
                              }
                              const fromU = document.getElementById('fromUnit').value;
                              const toU = document.getElementById('toUnit').value;
                              const out = convertCivilUnits(num, fromU, toU);
                              const summary = `${'$'}{num} ${'$'}{fromU} = ${'$'}{out.toFixed(4)} ${'$'}{toU}`;
                              document.getElementById('resultOutput').textContent = summary;
                              historyItems.unshift({ summary });
                              saveConversions(historyItems.slice(0, 20));
                              renderHistory(historyItems);
                            });
                            renderHistory(historyItems);
                            ===END_FILE===
                        """.trimIndent()
                        Result.success(aiTextResponse(bePayload, tokens = 80))
                    }
                    prompt.contains("QA & Test Engineering Team") -> {
                        qaTeamCalls++
                        val qaPayload = """
                            ===FILE: tests/tests.json===
                            {
                              "testCases": [
                                { "id": "TC1", "name": "Convert meters to feet accurately", "expected": "1 m = 3.2808 ft" },
                                { "id": "TC2", "name": "Reject non-numeric or empty input", "expected": "Visible error banner shown" },
                                { "id": "TC3", "name": "Persist conversion history in localStorage", "expected": "loadConversions returns saved entries" },
                                { "id": "TC4", "name": "Corrupt JSON recovery returns empty array", "expected": "Graceful fallback without throwing" }
                              ]
                            }
                            ===END_FILE===
                            ===FILE: tests/run_tests.html===
                            <!DOCTYPE html>
                            <html lang="en">
                            <head><meta charset="UTF-8" /><title>Unit Converter Tests</title></head>
                            <body>
                              <h1>Civil Unit Converter Tests</h1>
                              <pre id="results"></pre>
                              <script src="../storage.js"></script>
                              <script>
                                function assert(cond, msg) { if (!cond) throw new Error(msg); }
                                assert(typeof loadConversions === 'function', 'loadConversions exists');
                                assert(typeof saveConversions === 'function', 'saveConversions exists');
                                document.getElementById('results').textContent = 'PASS';
                              </script>
                            </body>
                            </html>
                            ===END_FILE===
                        """.trimIndent()
                        Result.success(aiTextResponse(qaPayload, tokens = 50))
                    }
                    prompt.contains("Technical Architect") ->
                        Result.success(aiTextResponse("DOM IDs: converterForm, categorySelect, valueInput, fromUnit, toUnit, convertBtn, resultOutput, historyList, errorBanner.", tokens = 35))
                    else ->
                        Result.success(aiTextResponse("Civil engineering unit converter calculator with length & stress conversions.", tokens = 25))
                }
            }
        }

        var exportedZipToDelete: File? = null
        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)

            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "calculator",
                    description = "civil engineering",
                    requirements = "unit converter",
                    priority = ProjectPriority.HIGH
                )
            )
            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                BackupExporter(context),
                FactoryWorkspaceManager(File(tempRoot, "workspaces")),
                FactoryRunStore(File(tempRoot, "runs"))
            )
            val run = factoryRepo.startOrResumeRun(projectId, requireFounderApproval = false)
            exportedZipToDelete = File(run.zipDeliverablePath)

            assertEquals(1, frontendTeamCalls)
            assertEquals(1, databaseTeamCalls)
            assertEquals(1, backendTeamCalls)
            assertEquals(1, qaTeamCalls)
            assertEquals(FactoryRunStatus.COMPLETED, run.status)
            assertNotNull(run.buildReport)
            assertTrue(run.buildReport!!.passed)
            assertNotNull(run.testReport)
            assertTrue(run.testReport!!.passed)
            assertEquals(8, run.testReport!!.totalTests)
            assertEquals(8, run.testReport!!.passedTests)
            assertNotNull(run.securityReport)
            assertTrue(run.securityReport!!.passed)
            assertTrue(exportedZipToDelete.exists())
        } finally {
            exportedZipToDelete?.delete()
            db.close()
        }
    }

    @Test
    fun platformSwitchWipesStaleAndroidFilesAndFactoryTasksBeforePortableWebBuild() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("ONLY `index.html` and `styles.css`") ->
                        Result.success(aiTextResponse(validGeneratedCodePayload().substringBefore("===FILE: storage.js==="), tokens = 50))
                    prompt.contains("ONLY `storage.js`") ->
                        Result.success(aiTextResponse("===FILE: storage.js===\n" + validGeneratedCodePayload().substringAfter("===FILE: storage.js===").substringBefore("===FILE: app.js==="), tokens = 40))
                    prompt.contains("ONLY `app.js`") ->
                        Result.success(aiTextResponse("===FILE: app.js===\n" + validGeneratedCodePayload().substringAfter("===FILE: app.js===").substringBefore("===FILE: tests/tests.json==="), tokens = 60))
                    prompt.contains("QA & Test Engineering Team") ->
                        Result.success(aiTextResponse("===FILE: tests/tests.json===\n" + validGeneratedCodePayload().substringAfter("===FILE: tests/tests.json==="), tokens = 40))
                    else ->
                        Result.success(aiTextResponse("DOM IDs: taskForm, taskInput, addTaskBtn, taskList, errorBanner.", tokens = 30))
                }
            }
        }

        val workspaceManager = FactoryWorkspaceManager(File(tempRoot, "switch_ws"))
        var webZipToDelete: File? = null
        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "TaskSwitchApp",
                    description = "Offline task manager",
                    requirements = "Add, edit, toggle complete and delete tasks offline",
                    priority = ProjectPriority.HIGH
                )
            )
            // Seed stale Android Kotlin files inside the workspace & stale factory Room task from an earlier Android run
            val staleDir = workspaceManager.workspaceDirForProject(projectId, "TaskSwitchApp")
            workspaceManager.writeWorkspaceFile(staleDir, "app/src/main/java/com/generated/app/AppLogic.kt", "bad stale kotlin")
            workspaceManager.writeWorkspaceFile(staleDir, "settings.gradle.kts", "rootProject.name = \"stale\"")
            db.taskDao().insertTask(
                com.gyama.app.data.local.entity.TaskEntity(
                    projectId = projectId,
                    title = "[BACKEND] Stale Android task",
                    notes = "Assigned by GYAMA Planning Agent",
                    status = TaskStatus.TODO
                )
            )

            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                BackupExporter(context),
                workspaceManager,
                FactoryRunStore(File(tempRoot, "switch_runs"))
            )
            val webRun = factoryRepo.startOrResumeRun(
                projectId = projectId,
                targetPlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeIfPausedOrInterrupted = false,
                requireFounderApproval = false
            )
            webZipToDelete = File(webRun.zipDeliverablePath)

            assertEquals(FactoryRunStatus.COMPLETED, webRun.status)
            assertTrue(webRun.buildReport?.passed == true)
            val finalFiles = workspaceManager.listWorkspaceFiles(staleDir).map { it.relativePath }
            assertFalse("Stale Kotlin files must be wiped on fresh Web run", finalFiles.any { it.endsWith(".kt") || it.endsWith(".kts") })
            assertTrue(finalFiles.contains("index.html"))
            assertTrue(finalFiles.contains("app.js"))
            val remainingTasks = db.taskDao().getTasksForProjectSnapshot(projectId)
            assertFalse(remainingTasks.any { it.title == "[BACKEND] Stale Android task" })
        } finally {
            webZipToDelete?.delete()
            db.close()
        }
    }

    @Test
    fun groqSingleModel429IsolatesHealthySiblingModelDuringAutonomousFactoryRun() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val groqTpm429 = """{"error":{"message":"Rate limit reached for model `openai/gpt-oss-20b` in organization `org_test` service tier `on_demand` on tokens per minute (TPM): Limit 8000, Used 6176, Requested 3420. Please try again in 11.97s. Need more tokens? Upgrade at https://console.groq.com/settings/billing"}}"""
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(
                    AiHttpResponse(
                        200,
                        """{"data":[
                            {"id":"openai/gpt-oss-20b","context_window":131072},
                            {"id":"openai/gpt-oss-120b","context_window":131072}
                        ]}""",
                        headers = mapOf("x-ratelimit-limit-requests" to "1000", "x-ratelimit-remaining-requests" to "997")
                    )
                )

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val model = JSONObject(jsonBody).optString("model")
                if (model == "openai/gpt-oss-20b") {
                    return Result.success(AiHttpResponse(429, groqTpm429))
                }
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("ONLY `index.html` and `styles.css`") ->
                        Result.success(aiTextResponse(validGeneratedCodePayload().substringBefore("===FILE: storage.js==="), tokens = 50))
                    prompt.contains("ONLY `storage.js`") ->
                        Result.success(aiTextResponse("===FILE: storage.js===\n" + validGeneratedCodePayload().substringAfter("===FILE: storage.js===").substringBefore("===FILE: app.js==="), tokens = 40))
                    prompt.contains("ONLY `app.js`") ->
                        Result.success(aiTextResponse("===FILE: app.js===\n" + validGeneratedCodePayload().substringAfter("===FILE: app.js===").substringBefore("===FILE: tests/tests.json==="), tokens = 60))
                    prompt.contains("QA & Test Engineering Team") ->
                        Result.success(aiTextResponse("===FILE: tests/tests.json===\n" + validGeneratedCodePayload().substringAfter("===FILE: tests/tests.json==="), tokens = 40))
                    else ->
                        Result.success(aiTextResponse("Architecture & specs ready.", tokens = 25))
                }
            }
        }

        var zipToDelete: File? = null
        try {
            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val m20 = db.aiModelDao().findByProviderAndModelId("groq", "openai/gpt-oss-20b")!!
            aiRepo.setDefaultModel(m20)

            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "SiblingSafeApp",
                    description = "Task tracker",
                    requirements = "Add, edit and delete tasks offline",
                    priority = ProjectPriority.HIGH
                )
            )
            val factoryRepo = ProductFactoryRepository(
                db,
                aiRepo,
                BackupExporter(context),
                FactoryWorkspaceManager(File(tempRoot, "sibling_ws")),
                FactoryRunStore(File(tempRoot, "sibling_runs"))
            )
            val run = factoryRepo.startOrResumeRun(projectId, requireFounderApproval = false)
            zipToDelete = File(run.zipDeliverablePath)

            assertEquals(FactoryRunStatus.COMPLETED, run.status)
            assertEquals("openai/gpt-oss-120b", run.usedAiModelId)
            val groqBundle = aiRepo.observeProviderBundles().first().first { it.provider.id == "groq" }
            assertTrue("Healthy sibling 120b must keep Groq CONNECTED & ready", groqBundle.readyModelCount >= 1)
        } finally {
            zipToDelete?.delete()
            db.close()
        }
    }

    @Test
    fun founderApprovalGatePausesResumesAndRecordsMemoryAndSelfAuditAndRuntimeSmoke() = runTest {
        val db = buildInMemoryDb()
        val keyManager = ApiKeyManager(MemorySecretStore())
        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.success(AiHttpResponse(200, """{"data":[{"id":"llama-3.3-70b-versatile","context_window":131072}]}"""))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                val prompt = extractUserPrompt(jsonBody)
                return when {
                    prompt.contains("ONLY `index.html` and `styles.css`") ->
                        Result.success(aiTextResponse(validGeneratedCodePayload().substringBefore("===FILE: storage.js==="), tokens = 50))
                    prompt.contains("ONLY `storage.js`") ->
                        Result.success(aiTextResponse("===FILE: storage.js===\n" + validGeneratedCodePayload().substringAfter("===FILE: storage.js===").substringBefore("===FILE: app.js==="), tokens = 40))
                    prompt.contains("ONLY `app.js`") ->
                        Result.success(aiTextResponse("===FILE: app.js===\n" + validGeneratedCodePayload().substringAfter("===FILE: app.js===").substringBefore("===FILE: tests/tests.json==="), tokens = 60))
                    prompt.contains("QA & Test Engineering Team") ->
                        Result.success(aiTextResponse("===FILE: tests/tests.json===\n" + validGeneratedCodePayload().substringAfter("===FILE: tests/tests.json==="), tokens = 40))
                    else ->
                        Result.success(aiTextResponse("Specs & blueprint verified.", tokens = 25))
                }
            }
        }

        var zipToDelete: File? = null
        try {
            // 1. Verify 15 agent contracts & 5 resource register categories
            assertEquals(15, FactoryAgentRole.entries.size)
            assertEquals(15, AgentRoleRegistry.contracts.size)
            FreeResourceCatalog.seedIfNeeded(db.resourceRegisterDao(), keyManager)
            val registers = db.resourceRegisterDao().getAllResourcesSnapshot()
            ResourceRegisterCategory.entries.forEach { cat ->
                assertTrue("Expected seeded resource for $cat", registers.any { it.category == cat.name })
            }

            val aiRepo = AiProviderRepository(db, keyManager, ProviderAdapterRegistry.default(mockHttp))
            setupVerifiedFreeGroq(aiRepo)
            val projectId = db.projectDao().insertProject(
                ProjectEntity(
                    name = "EnterpriseTask",
                    description = "Task workflow",
                    requirements = "Create, complete and delete tasks",
                    priority = ProjectPriority.HIGH
                )
            )
            val wsManager = FactoryWorkspaceManager(File(tempRoot, "gate_ws"))
            val factoryRepo = ProductFactoryRepository(
                database = db,
                aiProviderRepository = aiRepo,
                exporter = BackupExporter(context),
                workspaceManager = wsManager,
                runStore = FactoryRunStore(File(tempRoot, "gate_runs")),
                runtimeSmokeVerifier = StaticContractRuntimeSmokeVerifier()
            )

            // 2. First run with requireFounderApproval = true must pause cleanly at Stage 5
            val pausedRun = factoryRepo.startOrResumeRun(
                projectId = projectId,
                targetPlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeIfPausedOrInterrupted = false,
                requireFounderApproval = true
            )
            assertEquals(FactoryRunStatus.AWAITING_FOUNDER_APPROVAL, pausedRun.status)
            val pendingApproval = db.founderApprovalDao().getPendingApprovalForProject(projectId)
            assertNotNull(pendingApproval)

            // 3. Approve in Room + resume -> must complete all 17 stages
            factoryRepo.submitFounderApprovalDecision(projectId, FounderApprovalStatus.APPROVED, "Looks good, ship it")
            val completedRun = factoryRepo.startOrResumeRun(
                projectId = projectId,
                targetPlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
                resumeIfPausedOrInterrupted = true,
                requireFounderApproval = true
            )
            zipToDelete = File(completedRun.zipDeliverablePath)
            assertEquals(FactoryRunStatus.COMPLETED, completedRun.status)
            assertEquals(15, completedRun.agentExecutions.size)

            // 4. Verify ProjectMemoryEntity snapshot + Lifecycle Health Check + SelfAuditReportEntity
            val memory = db.projectMemoryDao().getMemoryForProject(projectId)
            assertNotNull(memory)
            assertEquals("v1.0", memory!!.versionTag)

            val health = factoryRepo.checkProjectLifecycleHealth(projectId)
            assertEquals("HEALTHY", health.status)
            assertTrue(health.zipExists)

            val audit = factoryRepo.runSelfAudit("GLOBAL_COMPANY")
            assertEquals(1, audit.totalRunsAnalyzed)
            assertEquals(100, audit.completionRatePercent)
            assertNotNull(db.selfAuditReportDao().getLatestReport())
        } finally {
            zipToDelete?.delete()
            db.close()
        }
    }

    @Test
    fun destructiveStubRepairResponseIsRejectedWithoutOverwritingValidFile() = runTest {
        val wsManager = FactoryWorkspaceManager(File(tempRoot, "stub_guard_ws"))
        val repairEngine = FactoryCodeRepairEngine(wsManager)
        val projectDir = wsManager.workspaceDirForProject(99L, "StubGuard")
        val substantialJs = """
            // Existing substantial production module exceeding 300 chars
            const STORAGE_KEY = 'stub_guard_items';
            function loadItems() {
              try {
                const raw = localStorage.getItem(STORAGE_KEY);
                return raw ? JSON.parse(raw) : [];
              } catch (e) {
                return [];
              }
            }
            function saveItems(items) {
              localStorage.setItem(STORAGE_KEY, JSON.stringify(items));
            }
        """.trimIndent()
        wsManager.writeWorkspaceFile(projectDir, "app.js", substantialJs)

        val stubOutcome = repairEngine.attemptTargetedFix(
            projectDir = projectDir,
            projectName = "StubGuard",
            requirements = "Preserve storage functions",
            diagnostics = listOf(
                BuildDiagnostic(
                    category = "JS_TEST",
                    filePath = "app.js",
                    lineNumber = 1,
                    message = "Simulated check",
                    severity = "ERROR"
                )
            ),
            failedTests = emptyList(),
            previousRecoveryAttempts = emptyList(),
            knownAvoidanceNotes = emptyList(),
            targetPlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
            executeAi = { _ ->
                com.gyama.app.core.ai.AiRoutingOutcome.Success(
                    response = com.gyama.app.core.ai.AiResponse(
                        providerId = "groq",
                        providerName = "Groq",
                        modelId = "test-model",
                        text = "===FILE: app.js===\n// todo\n===END_FILE===",
                        promptTokens = 5,
                        completionTokens = 5,
                        totalTokens = 10
                    ),
                    usedProvider = com.gyama.app.data.local.entity.AiProviderEntity(
                        id = "groq",
                        displayName = "Groq",
                        isBuiltIn = true,
                        officialWebsiteUrl = "https://groq.com",
                        officialDocsUrl = "https://console.groq.com/docs",
                        apiKeyPageUrl = "https://console.groq.com/keys",
                        baseUrl = "https://api.groq.com/openai/v1",
                        modelsEndpoint = "/models",
                        apiFormat = com.gyama.app.core.ai.ApiFormat.OPENAI_COMPATIBLE,
                        authType = com.gyama.app.core.ai.AuthType.BEARER_TOKEN
                    ),
                    usedKey = com.gyama.app.data.local.entity.AiApiKeyEntity(
                        id = "k1",
                        providerId = "groq",
                        nickname = "k",
                        maskedHint = "••••1234"
                    ),
                    usedModel = com.gyama.app.data.local.entity.AiModelEntity(
                        providerId = "groq",
                        modelId = "test-model",
                        displayName = "Test"
                    ),
                    costClassification = com.gyama.app.core.ai.CostClassification.FREE_VERIFIED
                )
            }
        )

        assertTrue("Destructive <40 char stub must be rejected", stubOutcome.modifiedFiles.isEmpty())
        assertEquals(substantialJs, wsManager.readWorkspaceFile(projectDir, "app.js").getOrThrow())
    }
}
