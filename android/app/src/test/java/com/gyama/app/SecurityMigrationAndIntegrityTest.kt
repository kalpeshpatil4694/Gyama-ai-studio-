package com.gyama.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.AiHttpResponse
import com.gyama.app.core.ai.AiRequest
import com.gyama.app.core.ai.AiRoutingEngine
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.ai.ApiFormat
import com.gyama.app.core.ai.AuthType
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.ModelAvailabilityStatus
import com.gyama.app.core.ai.ModelPolicyEngine
import com.gyama.app.core.ai.ModelRegistrationProfileCodec
import com.gyama.app.core.ai.ProviderAdapterRegistry
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.export.BackupJsonBuilder
import com.gyama.app.core.export.MarkdownSpecBuilder
import com.gyama.app.core.factory.CloudBuildDelegationEngine
import com.gyama.app.core.factory.CloudBuildState
import com.gyama.app.core.future.FreeResourceCatalog
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.SecretKeyStore
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.AiQuotaUsageEntity
import com.gyama.app.data.local.entity.FounderApprovalEntity
import com.gyama.app.data.local.entity.FounderApprovalStatus
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.ProjectMemoryEntity
import com.gyama.app.data.local.entity.ResourceConnectionState
import com.gyama.app.data.local.entity.SelfAuditReportEntity
import com.gyama.app.data.local.entity.TaskEntity
import com.gyama.app.data.repository.AiProviderRepository
import com.gyama.app.data.repository.GyamaRepository
import com.gyama.app.ui.viewmodel.AiProviderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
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
import java.io.File
import java.util.concurrent.Executor

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SecurityMigrationAndIntegrityTest {

    private lateinit var context: Context
    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // 3. Backup exclusion XML verification (both encrypted and legacy plaintext prefs excluded)
    @Test
    fun backupAndDataExtractionRulesExcludeAllSecretPreferenceFiles() {
        val backupXml = File("src/main/res/xml/backup_rules.xml").readText()
        val extractionXml = File("src/main/res/xml/data_extraction_rules.xml").readText()

        assertTrue("backup_rules.xml must exclude gyama_secure_prefs.xml", backupXml.contains("gyama_secure_prefs.xml"))
        assertTrue("backup_rules.xml must exclude gyama_private_prefs.xml", backupXml.contains("gyama_private_prefs.xml"))

        assertTrue("data_extraction_rules.xml must exclude gyama_secure_prefs.xml", extractionXml.contains("gyama_secure_prefs.xml"))
        assertTrue("data_extraction_rules.xml must exclude gyama_private_prefs.xml", extractionXml.contains("gyama_private_prefs.xml"))
        // Ensure both cloud-backup and device-transfer sections exist and have exclusions
        assertTrue(extractionXml.contains("<cloud-backup>"))
        assertTrue(extractionXml.contains("<device-transfer>"))
        assertEquals(2, Regex("gyama_secure_prefs\\.xml").findAll(extractionXml).count())
        assertEquals(2, Regex("gyama_private_prefs\\.xml").findAll(extractionXml).count())
    }

    // 17. Real SQLite/Room v1 -> v2 non-destructive migration preserves Projects & Tasks
    @Test
    fun roomMigrationFromV1ToV2PreservesProjectsAndTasks() = runTest {
        val dbName = "gyama_migration_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        // Step 1: Create real Phase 1 (v1) SQLite database and seed data
        val v1Helper = object : SQLiteOpenHelper(context, dbName, null, 1) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `projects` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `requirements` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `priority` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tasks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_projectId` ON `tasks` (`projectId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notifications` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `titleEn` TEXT NOT NULL,
                        `titleMr` TEXT NOT NULL,
                        `messageEn` TEXT NOT NULL,
                        `messageMr` TEXT NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `deliverable_files` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER,
                        `fileName` TEXT NOT NULL,
                        `filePath` TEXT NOT NULL,
                        `format` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT INTO projects (id, name, description, requirements, status, priority, createdAt, updatedAt) " +
                        "VALUES (1, 'ज्ञानमा प्रोजेक्ट', 'मराठी वर्णन', 'Offline Room', 'IN_PROGRESS', 'HIGH', 1000, 1000)"
                )
                db.execSQL(
                    "INSERT INTO tasks (id, projectId, title, notes, status, createdAt, updatedAt) " +
                        "VALUES (10, 1, 'पहिली पायरी', 'नोंद', 'DONE', 1000, 1000)"
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        v1Helper.writableDatabase.close()
        v1Helper.close()

        // Step 2: Open with Room v5 + MIGRATION_1_2 + MIGRATION_2_3 + MIGRATION_3_4 + MIGRATION_4_5
        val migratedDb = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .addMigrations(
                GyamaDatabase.MIGRATION_1_2,
                GyamaDatabase.MIGRATION_2_3,
                GyamaDatabase.MIGRATION_3_4,
                GyamaDatabase.MIGRATION_4_5, GyamaDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()

        try {
            val projects = migratedDb.projectDao().getAllProjectsSnapshot()
            val tasks = migratedDb.taskDao().getAllTasksSnapshot()
            assertEquals(1, projects.size)
            assertEquals("ज्ञानमा प्रोजेक्ट", projects.first().name)
            assertEquals(ProjectPriority.HIGH, projects.first().priority)
            assertEquals(1, tasks.size)
            assertEquals("पहिली पायरी", tasks.first().title)
            assertEquals(TaskStatus.DONE, tasks.first().status)

            // Verify new v2 tables exist and are writable
            assertTrue(migratedDb.aiProviderDao().getAllProvidersSnapshot().isEmpty())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    // 18 & 19. Restart persistence + no stale project overwrite + no duplicate DONE notifications
    @Test
    fun repositoryPreventsStaleOverwritesDuplicateDoneAlertsAndPersistsAcrossReopen() = runTest {
        val dbName = "gyama_persist_test_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val db1 = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val repo1 = GyamaRepository(db1, BackupExporter(context))

        val projectId = repo1.createProject(
            name = "Original Name",
            description = "Initial Desc",
            requirements = "Req 1",
            priority = ProjectPriority.MEDIUM
        )
        val staleSnapshot = db1.projectDao().getProjectById(projectId)!!

        // Simulate user editing the project name & description
        repo1.updateProject(staleSnapshot.copy(name = "Updated Name", description = "Updated Desc"))

        // Add task using the STALE project object — must NOT overwrite "Updated Name" or "Updated Desc"!
        repo1.addTask(staleSnapshot, "Build Secure Vault")
        val afterAdd = db1.projectDao().getProjectById(projectId)!!
        assertEquals("Updated Name", afterAdd.name)
        assertEquals("Updated Desc", afterAdd.description)

        val task = db1.taskDao().getTasksForProjectSnapshot(projectId).first()

        // Mark task DONE twice — must emit ONLY ONE "Task Completed" notification
        repo1.updateTaskStatus(staleSnapshot, task, TaskStatus.DONE)
        val doneTask = db1.taskDao().getTaskById(task.id)!!
        repo1.updateTaskStatus(staleSnapshot, doneTask, TaskStatus.DONE)

        val notifications = db1.notificationDao().observeNotifications().first()
        val completedAlerts = notifications.filter { it.titleEn == "Task Completed" }
        assertEquals(1, completedAlerts.size)
        assertEquals(ProjectStatus.COMPLETED, db1.projectDao().getProjectById(projectId)!!.status)
        db1.close()

        // Reopen database (simulated app restart) and verify full persistence
        val db2 = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        try {
            val persistedProject = db2.projectDao().getProjectById(projectId)
            val persistedTasks = db2.taskDao().getTasksForProjectSnapshot(projectId)
            assertNotNull(persistedProject)
            assertEquals("Updated Name", persistedProject!!.name)
            assertEquals(ProjectStatus.COMPLETED, persistedProject.status)
            assertEquals(1, persistedTasks.size)
            assertEquals(TaskStatus.DONE, persistedTasks.first().status)
        } finally {
            db2.close()
            context.deleteDatabase(dbName)
        }
    }

    // 20. Backup JSON & Markdown integrity (Marathi/Unicode, v2.1.0, PROJECTS_AND_TASKS_ONLY, zero API keys)
    @Test
    fun backupJsonAndMarkdownPreserveMarathiAndExcludeSecrets() {
        val project = ProjectEntity(
            id = 42L,
            name = "ज्ञानमा मोबाईल अ‍ॅप",
            description = "पूर्णपणे ऑफलाइन आणि शून्य-खर्च नियंत्रण केंद्र",
            requirements = "मराठी समर्थन",
            status = ProjectStatus.IN_PROGRESS,
            priority = ProjectPriority.HIGH
        )
        val task = TaskEntity(
            id = 7L,
            projectId = 42L,
            title = "सुरक्षा तपासणी पूर्ण करा",
            notes = "API Key बॅकअपमध्ये नसते",
            status = TaskStatus.DONE
        )

        val jsonText = BackupJsonBuilder.buildProjectsAndTasksBackupJson(listOf(project), listOf(task), 1_700_000_000_000L)
        val root = JSONObject(jsonText)
        assertEquals("GYAMA", root.getString("app"))
        assertEquals("2.1.0", root.getString("version"))
        assertEquals("PROJECTS_AND_TASKS_ONLY", root.getString("backupScope"))
        assertFalse(root.getBoolean("includesApiKeys"))
        assertFalse(root.getBoolean("includesAiProviderConfig"))
        assertFalse(root.getBoolean("includesChatHistory"))
        assertEquals("ज्ञानमा मोबाईल अ‍ॅप", root.getJSONArray("projects").getJSONObject(0).getString("name"))
        assertEquals("सुरक्षा तपासणी पूर्ण करा", root.getJSONArray("tasks").getJSONObject(0).getString("title"))
        assertFalse(jsonText.contains("gsk_"))
        assertFalse(jsonText.contains("AIza"))

        val md = MarkdownSpecBuilder.buildSpecMarkdown(project, listOf(task), 1_700_000_000_000L)
        assertTrue(md.contains("GYAMA v2.1.0"))
        assertTrue(md.contains("ज्ञानमा मोबाईल अ‍ॅप"))
        assertTrue(md.contains("[x] सुरक्षा तपासणी पूर्ण करा"))
    }

    // 21. ViewModel exception safety, no stuck loading flags, prompt preservation on failure
    @Test
    fun aiProviderViewModelHandlesErrorsWithoutStuckLoaderAndPreservesPromptOnFailure() = runTest {
        val directExecutor = Executor(Runnable::run)
        val db = Room.inMemoryDatabaseBuilder(context, GyamaDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(directExecutor)
            .setTransactionExecutor(directExecutor)
            .build()
        val memoryStore = object : SecretKeyStore {
            private val m = mutableMapOf<String, String>()
            override fun isAvailable(): Boolean = true
            override fun putSecret(keyId: String, secret: String) { m[keyId] = secret }
            override fun getSecret(keyId: String): String? = m[keyId]
            override fun removeSecret(keyId: String) { m.remove(keyId) }
        }
        val failingClient = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                Result.failure(RuntimeException("Simulated network crash"))

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> =
                Result.failure(RuntimeException("Simulated send crash"))
        }

        try {
            val repo = AiProviderRepository(
                db = db,
                apiKeyManager = ApiKeyManager(memoryStore),
                adapterRegistry = ProviderAdapterRegistry.default(failingClient)
            )
            // Seed the built-in provider rows before inserting a key that references Groq.
            // The production database seeds these providers during normal app initialization.
            repo.seedBuiltInCatalogIfNeeded()
            advanceUntilIdle()

            val vm = AiProviderViewModel(repo)
            // uiState uses SharingStarted.WhileSubscribed; keep a collector active so
            // StateFlow observes and publishes ViewModel banner/state changes in this test.
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.uiState.collect { }
            }
            advanceUntilIdle()

            // Add a key so provider is ready, then send prompt that fails
            repo.addApiKey("groq", "Test Key", "gsk_test_1234567890")
            advanceUntilIdle()

            var promptCleared = false
            vm.sendPrompt("Keep this prompt if request fails") {
                promptCleared = true
            }
            advanceUntilIdle()

            assertFalse("Prompt must NOT be cleared on failed send", promptCleared)
            assertFalse("Loader must NOT be stuck after failure", vm.uiState.value.isSendingPrompt)
            assertNotNull("Error banner must be shown", vm.uiState.value.actionBanner)
            assertTrue(vm.uiState.value.actionBanner!!.isError)
        } finally {
            db.close()
        }
    }

    // 22. Real SQLite/Room v2 -> v3 non-destructive migration preserves existing AI providers, keys, models & knowledge
    @Test
    fun roomMigrationFromV2ToV3PreservesExistingAiProvidersAndModels() = runTest {
        val dbName = "gyama_migration_v2_v3_${System.currentTimeMillis()}.db"
        context.deleteDatabase(dbName)

        val v2Helper = object : SQLiteOpenHelper(context, dbName, null, 2) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `projects` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `requirements` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `priority` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tasks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_projectId` ON `tasks` (`projectId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notifications` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `titleEn` TEXT NOT NULL,
                        `titleMr` TEXT NOT NULL,
                        `messageEn` TEXT NOT NULL,
                        `messageMr` TEXT NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `deliverable_files` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER,
                        `fileName` TEXT NOT NULL,
                        `filePath` TEXT NOT NULL,
                        `format` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_providers` (
                        `id` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `isBuiltIn` INTEGER NOT NULL,
                        `officialWebsiteUrl` TEXT NOT NULL,
                        `officialDocsUrl` TEXT NOT NULL,
                        `apiKeyPageUrl` TEXT NOT NULL,
                        `baseUrl` TEXT NOT NULL,
                        `modelsEndpoint` TEXT NOT NULL,
                        `apiFormat` TEXT NOT NULL,
                        `authType` TEXT NOT NULL,
                        `customAuthHeaderName` TEXT NOT NULL,
                        `nonSecretHeadersJson` TEXT NOT NULL,
                        `supportsModelDiscovery` INTEGER NOT NULL,
                        `freeTierStatus` TEXT NOT NULL,
                        `freeQuotaDocs` TEXT NOT NULL,
                        `rateLimitDocs` TEXT NOT NULL,
                        `lastVerifiedDate` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `isManuallyPaused` INTEGER NOT NULL,
                        `allowUnknownCostApproval` INTEGER NOT NULL,
                        `priorityOrder` INTEGER NOT NULL,
                        `healthStatus` TEXT NOT NULL,
                        `requestCountEstimate` INTEGER NOT NULL,
                        `totalTokensReported` INTEGER NOT NULL,
                        `providerReportedQuota` TEXT NOT NULL,
                        `lastSuccessAt` INTEGER,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_api_keys` (
                        `id` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `nickname` TEXT NOT NULL,
                        `maskedHint` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `healthStatus` TEXT NOT NULL,
                        `lastSuccessAt` INTEGER,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_api_keys_providerId` ON `ai_api_keys` (`providerId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_models` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `contextWindow` INTEGER,
                        `supportsJsonMode` INTEGER NOT NULL,
                        `supportsVision` INTEGER NOT NULL,
                        `supportsTools` INTEGER NOT NULL,
                        `supportsStreaming` INTEGER NOT NULL,
                        `isFreeVerified` INTEGER NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `isDiscovered` INTEGER NOT NULL,
                        `lastTestStatus` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_models_providerId` ON `ai_models` (`providerId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_models_providerId_modelId` ON `ai_models` (`providerId`, `modelId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_chat_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `providerId` TEXT,
                        `providerName` TEXT,
                        `modelId` TEXT,
                        `taskType` TEXT NOT NULL,
                        `totalTokens` INTEGER,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `operational_knowledge` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `taskType` TEXT NOT NULL,
                        `succeeded` INTEGER NOT NULL,
                        `summary` TEXT NOT NULL,
                        `failureReason` TEXT,
                        `isUserVerified` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT INTO ai_providers (id, displayName, isBuiltIn, officialWebsiteUrl, officialDocsUrl, apiKeyPageUrl, baseUrl, modelsEndpoint, apiFormat, authType, customAuthHeaderName, nonSecretHeadersJson, supportsModelDiscovery, freeTierStatus, freeQuotaDocs, rateLimitDocs, lastVerifiedDate, isEnabled, isManuallyPaused, allowUnknownCostApproval, priorityOrder, healthStatus, requestCountEstimate, totalTokensReported, providerReportedQuota, lastSuccessAt, lastError, createdAt) " +
                        "VALUES ('groq', 'Groq Cloud', 1, 'https://groq.com', 'https://console.groq.com/docs', 'https://console.groq.com/keys', 'https://api.groq.com/openai/v1', '/models', 'OPENAI_COMPATIBLE', 'BEARER_TOKEN', '', '{}', 1, 'FREE_VERIFIED', 'Free', 'Limits', '2026-04-01', 1, 0, 0, 20, 'CONNECTED', 5, 1200, 'Requests: 25/30', 1000, NULL, 1000)"
                )
                db.execSQL(
                    "INSERT INTO ai_models (id, providerId, modelId, displayName, contextWindow, supportsJsonMode, supportsVision, supportsTools, supportsStreaming, isFreeVerified, isEnabled, isDefault, isDiscovered, lastTestStatus, createdAt) " +
                        "VALUES (1, 'groq', 'llama-3.3-70b-versatile', 'Llama 3.3 70B', 131072, 1, 0, 0, 0, 1, 1, 1, 0, 'CONNECTED', 1000)"
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        v2Helper.writableDatabase.close()
        v2Helper.close()

        val migratedDb = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .addMigrations(
                GyamaDatabase.MIGRATION_2_3,
                GyamaDatabase.MIGRATION_3_4,
                GyamaDatabase.MIGRATION_4_5, GyamaDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()

        try {
            val groq = migratedDb.aiProviderDao().getProviderById("groq")
            assertNotNull(groq)
            assertEquals(5, groq!!.requestCountEstimate)
            assertEquals(1200L, groq.totalTokensReported)
            val models = migratedDb.aiModelDao().getModelsForProvider("groq")
            assertEquals(1, models.size)
            assertEquals("llama-3.3-70b-versatile", models.first().modelId)
            assertTrue(migratedDb.aiEntitlementDao().getAllEntitlementsSnapshot().isEmpty())
            assertTrue(migratedDb.aiQuotaUsageDao().getAllQuotaUsageSnapshot().isEmpty())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    // 23. Real SQLite/Room v3 -> v4 non-destructive migration preserves paid policies, quota usage & adds intelligence telemetry
    @Test
    fun roomMigrationFromV3ToV4PreservesExistingPaidPoliciesUsageAndAddsIntelligenceColumns() = runTest {
        val dbName = "m34_${System.currentTimeMillis() % 100000}.db"
        context.deleteDatabase(dbName)

        val v3Helper = object : SQLiteOpenHelper(context, dbName, null, 3) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `projects` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `requirements` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `priority` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tasks` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_projectId` ON `tasks` (`projectId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `notifications` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `titleEn` TEXT NOT NULL,
                        `titleMr` TEXT NOT NULL,
                        `messageEn` TEXT NOT NULL,
                        `messageMr` TEXT NOT NULL,
                        `isRead` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `deliverable_files` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER,
                        `fileName` TEXT NOT NULL,
                        `filePath` TEXT NOT NULL,
                        `format` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_providers` (
                        `id` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `isBuiltIn` INTEGER NOT NULL,
                        `officialWebsiteUrl` TEXT NOT NULL,
                        `officialDocsUrl` TEXT NOT NULL,
                        `apiKeyPageUrl` TEXT NOT NULL,
                        `baseUrl` TEXT NOT NULL,
                        `modelsEndpoint` TEXT NOT NULL,
                        `apiFormat` TEXT NOT NULL,
                        `authType` TEXT NOT NULL,
                        `customAuthHeaderName` TEXT NOT NULL,
                        `nonSecretHeadersJson` TEXT NOT NULL,
                        `supportsModelDiscovery` INTEGER NOT NULL,
                        `freeTierStatus` TEXT NOT NULL,
                        `freeQuotaDocs` TEXT NOT NULL,
                        `rateLimitDocs` TEXT NOT NULL,
                        `lastVerifiedDate` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `isManuallyPaused` INTEGER NOT NULL,
                        `allowUnknownCostApproval` INTEGER NOT NULL,
                        `priorityOrder` INTEGER NOT NULL,
                        `healthStatus` TEXT NOT NULL,
                        `requestCountEstimate` INTEGER NOT NULL,
                        `totalTokensReported` INTEGER NOT NULL,
                        `providerReportedQuota` TEXT NOT NULL,
                        `lastSuccessAt` INTEGER,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `lastCatalogRefreshAt` INTEGER,
                        `lastCatalogFailedAt` INTEGER,
                        `catalogDataSource` TEXT NOT NULL DEFAULT '',
                        `catalogVersionTag` TEXT NOT NULL DEFAULT '',
                        `nextScheduledRefreshAt` INTEGER,
                        `accountPlanName` TEXT NOT NULL DEFAULT '',
                        `accountCreditsRemainingUsd` REAL,
                        `paidUsageEnabled` INTEGER NOT NULL DEFAULT 0,
                        `paidMaxSpendUsd` REAL NOT NULL DEFAULT 0.0,
                        `paidSpentUsd` REAL NOT NULL DEFAULT 0.0,
                        `paidPeriod` TEXT NOT NULL DEFAULT 'MONTHLY',
                        `paidPerTaskLimitUsd` REAL NOT NULL DEFAULT 0.0,
                        `paidHardCapSupportedByProvider` INTEGER NOT NULL DEFAULT 0,
                        `rpmLimit` INTEGER,
                        `rpdLimit` INTEGER,
                        `tpmLimit` INTEGER,
                        `tpdLimit` INTEGER,
                        `monthlyRequestLimit` INTEGER,
                        `monthlyTokenLimit` INTEGER,
                        `quotaResetAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_api_keys` (
                        `id` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `nickname` TEXT NOT NULL,
                        `maskedHint` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `healthStatus` TEXT NOT NULL,
                        `lastSuccessAt` INTEGER,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_api_keys_providerId` ON `ai_api_keys` (`providerId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_models` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `contextWindow` INTEGER,
                        `supportsJsonMode` INTEGER NOT NULL,
                        `supportsVision` INTEGER NOT NULL,
                        `supportsTools` INTEGER NOT NULL,
                        `supportsStreaming` INTEGER NOT NULL,
                        `isFreeVerified` INTEGER NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `isDiscovered` INTEGER NOT NULL,
                        `lastTestStatus` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `modelFamily` TEXT NOT NULL DEFAULT '',
                        `maxOutputTokens` INTEGER,
                        `inputPricePerMillionUsd` REAL,
                        `outputPricePerMillionUsd` REAL,
                        `freeTierEligible` INTEGER,
                        `accountAccessStatus` TEXT NOT NULL DEFAULT 'UNKNOWN',
                        `supportedEndpoint` TEXT NOT NULL DEFAULT '',
                        `supportsAudio` INTEGER NOT NULL DEFAULT 0,
                        `supportsEmbeddings` INTEGER NOT NULL DEFAULT 0,
                        `supportsReasoning` INTEGER NOT NULL DEFAULT 0,
                        `availabilityStatus` TEXT NOT NULL DEFAULT 'UNKNOWN_CHECKING',
                        `statusReason` TEXT NOT NULL DEFAULT '',
                        `paidUsageApproved` INTEGER NOT NULL DEFAULT 0,
                        `paidMaxSpendUsd` REAL NOT NULL DEFAULT 0.0,
                        `paidSpentUsd` REAL NOT NULL DEFAULT 0.0,
                        `lastVerifiedAt` INTEGER,
                        `capabilityTestSummary` TEXT NOT NULL DEFAULT '',
                        FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_models_providerId` ON `ai_models` (`providerId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_models_providerId_modelId` ON `ai_models` (`providerId`, `modelId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_chat_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `providerId` TEXT,
                        `providerName` TEXT,
                        `modelId` TEXT,
                        `taskType` TEXT NOT NULL,
                        `totalTokens` INTEGER,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `operational_knowledge` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `taskType` TEXT NOT NULL,
                        `succeeded` INTEGER NOT NULL,
                        `summary` TEXT NOT NULL,
                        `failureReason` TEXT,
                        `isUserVerified` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `errorCategory` TEXT NOT NULL DEFAULT '',
                        `httpStatus` INTEGER,
                        `safeErrorCode` TEXT NOT NULL DEFAULT '',
                        `recoveryAction` TEXT NOT NULL DEFAULT '',
                        `recoverySucceeded` INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_entitlements` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `planType` TEXT NOT NULL,
                        `planName` TEXT NOT NULL,
                        `verificationSource` TEXT NOT NULL,
                        `verificationStatus` TEXT NOT NULL,
                        `validFrom` INTEGER,
                        `validUntil` INTEGER,
                        `includedModelsCsv` TEXT NOT NULL,
                        `includedUsageSummary` TEXT NOT NULL,
                        `restrictionsNote` TEXT NOT NULL,
                        `resetPeriod` TEXT NOT NULL,
                        `creditsRemainingUsd` REAL,
                        `spendLimitUsd` REAL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_entitlements_providerId` ON `ai_entitlements` (`providerId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_quota_usage` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `keyId` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `periodKey` TEXT NOT NULL,
                        `taskType` TEXT NOT NULL,
                        `requestCount` INTEGER NOT NULL,
                        `promptTokens` INTEGER NOT NULL,
                        `completionTokens` INTEGER NOT NULL,
                        `totalTokens` INTEGER NOT NULL,
                        `estimatedCostUsd` REAL NOT NULL,
                        `providerRemainingRequests` INTEGER,
                        `providerLimitRequests` INTEGER,
                        `providerRemainingTokens` INTEGER,
                        `providerLimitTokens` INTEGER,
                        `resetAtMillis` INTEGER,
                        `lastErrorCode` TEXT,
                        `cooldownUntilMillis` INTEGER,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_quota_usage_providerId_keyId_modelId_periodKey_taskType` " +
                        "ON `ai_quota_usage` (`providerId`, `keyId`, `modelId`, `periodKey`, `taskType`)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_quota_usage_providerId` ON `ai_quota_usage` (`providerId`)")
                db.execSQL(
                    "INSERT INTO ai_providers (id, displayName, isBuiltIn, officialWebsiteUrl, officialDocsUrl, apiKeyPageUrl, baseUrl, modelsEndpoint, apiFormat, authType, customAuthHeaderName, nonSecretHeadersJson, supportsModelDiscovery, freeTierStatus, freeQuotaDocs, rateLimitDocs, lastVerifiedDate, isEnabled, isManuallyPaused, allowUnknownCostApproval, priorityOrder, healthStatus, requestCountEstimate, totalTokensReported, providerReportedQuota, lastSuccessAt, lastError, createdAt, paidUsageEnabled, paidMaxSpendUsd, paidSpentUsd) " +
                        "VALUES ('openai', 'OpenAI', 1, 'https://openai.com', 'https://platform.openai.com/docs', 'https://platform.openai.com/api-keys', 'https://api.openai.com/v1', '/models', 'OPENAI_COMPATIBLE', 'BEARER_TOKEN', '', '{}', 1, 'PAID_ONLY', 'Paid', 'Limits', '2026-04-01', 1, 0, 0, 50, 'CONNECTED', 3, 900, '', 1000, NULL, 1000, 1, 5.0, 1.25)"
                )
                db.execSQL(
                    "INSERT INTO ai_api_keys (id, providerId, nickname, maskedHint, isEnabled, healthStatus, lastSuccessAt, lastError, createdAt) " +
                        "VALUES ('key_openai_v3', 'openai', 'Work Key', '••••9999', 1, 'CONNECTED', 1000, NULL, 1000)"
                )
                db.execSQL(
                    "INSERT INTO ai_models (id, providerId, modelId, displayName, contextWindow, supportsJsonMode, supportsVision, supportsTools, supportsStreaming, isFreeVerified, isEnabled, isDefault, isDiscovered, lastTestStatus, createdAt, availabilityStatus, paidUsageApproved, paidMaxSpendUsd, paidSpentUsd) " +
                        "VALUES (7, 'openai', 'gpt-4o-mini', 'GPT-4o Mini', 128000, 1, 1, 1, 1, 0, 1, 1, 1, 'CONNECTED', 1000, 'PAID_APPROVAL_REQUIRED', 1, 3.0, 0.75)"
                )
                db.execSQL(
                    "INSERT INTO ai_entitlements (id, providerId, planType, planName, verificationSource, verificationStatus, validFrom, validUntil, includedModelsCsv, includedUsageSummary, restrictionsNote, resetPeriod, creditsRemainingUsd, spendLimitUsd, createdAt, updatedAt) " +
                        "VALUES (11, 'openai', 'PREPAID_CREDITS', 'Prepaid Wallet', 'API', 'API_VERIFIED', 1000, NULL, '*', '10 USD credits', '', 'NONE', 8.75, 10.0, 1000, 1000)"
                )
                db.execSQL(
                    "INSERT INTO ai_quota_usage (id, providerId, keyId, modelId, periodKey, taskType, requestCount, promptTokens, completionTokens, totalTokens, estimatedCostUsd, providerRemainingRequests, providerLimitRequests, providerRemainingTokens, providerLimitTokens, resetAtMillis, lastErrorCode, cooldownUntilMillis, updatedAt) " +
                        "VALUES (19, 'openai', 'key_openai_v3', 'gpt-4o-mini', '2026-12-03', 'GENERAL_CHAT', 4, 400, 200, 600, 1.25, 96, 100, 99400, 100000, NULL, NULL, NULL, 2000)"
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        v3Helper.writableDatabase.close()
        v3Helper.close()

        val migratedDb = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .addMigrations(GyamaDatabase.MIGRATION_3_4, GyamaDatabase.MIGRATION_4_5, GyamaDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        try {
            val openai = migratedDb.aiProviderDao().getProviderById("openai")!!
            assertTrue(openai.paidUsageEnabled)
            assertEquals(5.0, openai.paidMaxSpendUsd, 0.0001)
            assertEquals(1.25, openai.paidSpentUsd, 0.0001)
            assertEquals(3, openai.requestCountEstimate)
            assertEquals(900L, openai.totalTokensReported)

            val keys = migratedDb.aiApiKeyDao().getKeysForProvider("openai")
            assertEquals(1, keys.size)
            assertEquals("••••9999", keys.first().maskedHint)

            val model = migratedDb.aiModelDao().findByProviderAndModelId("openai", "gpt-4o-mini")!!
            assertTrue(model.paidUsageApproved)
            assertEquals(3.0, model.paidMaxSpendUsd, 0.0001)
            assertEquals(0.75, model.paidSpentUsd, 0.0001)
            assertTrue(model.retryEligible)
            assertTrue(model.isChatCapable)
            assertEquals(0, model.successCount)
            assertEquals(0, model.failureCount)
            assertEquals("", model.lastErrorCategory)
            assertEquals(null, model.lastCheckedAt)
            assertEquals(null, model.lastSuccessfulInferenceAt)
            assertEquals(null, model.avgLatencyMs)
            assertEquals(null, model.lastLatencyMs)

            val entitlements = migratedDb.aiEntitlementDao().getEntitlementsForProvider("openai")
            assertEquals(1, entitlements.size)
            assertEquals(8.75, entitlements.first().creditsRemainingUsd ?: 0.0, 0.0001)

            val usage = migratedDb.aiQuotaUsageDao().getQuotaUsageForProvider("openai")
            assertEquals(1, usage.size)
            assertEquals(4, usage.first().requestCount)
            assertEquals(600L, usage.first().totalTokens)
            assertEquals(1.25, usage.first().estimatedCostUsd, 0.0001)
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun securePrefsAesGcmEncryptsDigestsKeysAndFailsClosedOnTamper() {
        val rawBacking = context.getSharedPreferences("test_vault_${System.nanoTime()}", Context.MODE_PRIVATE)
        val keyBytes = ByteArray(32) { idx -> (idx + 17).toByte() }
        val testKey = javax.crypto.spec.SecretKeySpec(keyBytes, "AES")
        val prefs = com.gyama.app.core.security.SecurePrefs(
            prefsFactory = { rawBacking },
            keyProvider = { testKey }
        )
        assertTrue(prefs.isEncryptionAvailable)
        val secret = "gsk_live_aes_gcm_roundtrip_secret_value"
        prefs.putString("provider_key_1", secret)

        // Plaintext secret and plaintext key name must never appear in backing SharedPreferences
        val dumped = rawBacking.all.entries.joinToString("\n") { "${it.key}=${it.value}" }
        assertFalse(dumped.contains(secret))
        assertFalse(dumped.contains("provider_key_1"))
        assertEquals(secret, prefs.getString("provider_key_1"))

        // Tampering with ciphertext must fail closed via AEAD tag rejection
        val storedKeyName = rawBacking.all.keys.first()
        val rawVal = rawBacking.getString(storedKeyName, "")!!
        val tampered = rawVal.dropLast(4) + "AAAA"
        rawBacking.edit().putString(storedKeyName, tampered).commit()
        var threw = false
        try {
            prefs.getString("provider_key_1")
        } catch (_: com.gyama.app.core.security.SecureStorageUnavailableException) {
            threw = true
        }
        assertTrue("Expected AEAD tamper detection to throw SecureStorageUnavailableException", threw)
    }

    @Test
    fun roomMigrationFromV1ToV5PreservesExistingDataAndCreatesEnterpriseTables() = runTest {
        val dbName = "m15_${System.currentTimeMillis() % 100000}.db"
        context.deleteDatabase(dbName)

        val v1Helper = object : SQLiteOpenHelper(context, dbName, null, 1) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `requirements` TEXT NOT NULL, `status` TEXT NOT NULL, `priority` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `title` TEXT NOT NULL, `notes` TEXT NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_projectId` ON `tasks` (`projectId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `notifications` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `titleEn` TEXT NOT NULL, `titleMr` TEXT NOT NULL, `messageEn` TEXT NOT NULL, `messageMr` TEXT NOT NULL, `isRead` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `deliverable_files` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER, `fileName` TEXT NOT NULL, `filePath` TEXT NOT NULL, `format` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("INSERT INTO projects VALUES (1, 'v1 App', 'Desc', 'Req', 'IN_PROGRESS', 'HIGH', 1000, 1000)")
                db.execSQL("INSERT INTO tasks VALUES (1, 1, 'v1 Task', 'Note', 'TODO', 1000, 1000)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        v1Helper.writableDatabase.close()
        v1Helper.close()

        val migratedDb = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .addMigrations(
                GyamaDatabase.MIGRATION_1_2,
                GyamaDatabase.MIGRATION_2_3,
                GyamaDatabase.MIGRATION_3_4,
                GyamaDatabase.MIGRATION_4_5, GyamaDatabase.MIGRATION_5_6
            )
            .allowMainThreadQueries()
            .build()

        try {
            assertEquals(1, migratedDb.projectDao().getAllProjectsSnapshot().size)
            assertEquals("v1 App", migratedDb.projectDao().getProjectById(1L)?.name)
            assertEquals(1, migratedDb.taskDao().getTasksForProjectSnapshot(1L).size)

            // Verify all four v5 enterprise tables exist and are read/write functional
            val approvalId = migratedDb.founderApprovalDao().insert(
                FounderApprovalEntity(
                    projectId = 1L,
                    runId = "run_v5",
                    stageName = "PROJECT_BLUEPRINT",
                    gateTitle = "Blueprint Sign-off",
                    summary = "Approve plan",
                    status = FounderApprovalStatus.PENDING.name
                )
            )
            assertTrue(approvalId > 0L)

            FreeResourceCatalog.seedIfNeeded(migratedDb.resourceRegisterDao())
            assertTrue(migratedDb.resourceRegisterDao().getAllResourcesSnapshot().size >= 10)

            migratedDb.projectMemoryDao().upsert(
                ProjectMemoryEntity(
                    projectId = 1L,
                    versionTag = "v1.0",
                    summary = "Delivered v1.0",
                    architectureDecisions = "Portable Web",
                    deliveredArtifactsJson = "[]"
                )
            )
            assertEquals("v1.0", migratedDb.projectMemoryDao().getMemoryForProject(1L)?.versionTag)

            migratedDb.selfAuditReportDao().insert(
                SelfAuditReportEntity(
                    scope = "GLOBAL_COMPANY",
                    totalRunsAnalyzed = 1,
                    completionRatePercent = 100,
                    avgFixAttempts = 0.0,
                    verifiedFixRatePercent = 100,
                    topFailureCategories = "None",
                    recommendations = "Healthy"
                )
            )
            assertNotNull(migratedDb.selfAuditReportDao().getLatestReport())
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun roomMigrationFromV4ToV5PreservesAllV4DataAndSeedsEnterpriseTables() = runTest {
        val dbName = "m45_${System.currentTimeMillis() % 100000}.db"
        context.deleteDatabase(dbName)

        // Create a real v4 SQLite schema (v3 + 9 ai_models v4 telemetry columns)
        val v4Helper = object : SQLiteOpenHelper(context, dbName, null, 4) {
            override fun onCreate(db: SQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `projects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `requirements` TEXT NOT NULL, `status` TEXT NOT NULL, `priority` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER NOT NULL, `title` TEXT NOT NULL, `notes` TEXT NOT NULL, `status` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`projectId`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_projectId` ON `tasks` (`projectId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `notifications` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `titleEn` TEXT NOT NULL, `titleMr` TEXT NOT NULL, `messageEn` TEXT NOT NULL, `messageMr` TEXT NOT NULL, `isRead` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `deliverable_files` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `projectId` INTEGER, `fileName` TEXT NOT NULL, `filePath` TEXT NOT NULL, `format` TEXT NOT NULL, `sizeBytes` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `ai_providers` (`id` TEXT NOT NULL, `displayName` TEXT NOT NULL, `isBuiltIn` INTEGER NOT NULL, `officialWebsiteUrl` TEXT NOT NULL, `officialDocsUrl` TEXT NOT NULL, `apiKeyPageUrl` TEXT NOT NULL, `baseUrl` TEXT NOT NULL, `modelsEndpoint` TEXT NOT NULL, `apiFormat` TEXT NOT NULL, `authType` TEXT NOT NULL, `customAuthHeaderName` TEXT NOT NULL, `nonSecretHeadersJson` TEXT NOT NULL, `supportsModelDiscovery` INTEGER NOT NULL, `freeTierStatus` TEXT NOT NULL, `freeQuotaDocs` TEXT NOT NULL, `rateLimitDocs` TEXT NOT NULL, `lastVerifiedDate` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `isManuallyPaused` INTEGER NOT NULL, `allowUnknownCostApproval` INTEGER NOT NULL, `priorityOrder` INTEGER NOT NULL, `healthStatus` TEXT NOT NULL, `requestCountEstimate` INTEGER NOT NULL, `totalTokensReported` INTEGER NOT NULL, `providerReportedQuota` TEXT NOT NULL, `lastSuccessAt` INTEGER, `lastError` TEXT, `createdAt` INTEGER NOT NULL, `lastCatalogRefreshAt` INTEGER, `lastCatalogFailedAt` INTEGER, `catalogDataSource` TEXT NOT NULL DEFAULT '', `catalogVersionTag` TEXT NOT NULL DEFAULT '', `nextScheduledRefreshAt` INTEGER, `accountPlanName` TEXT NOT NULL DEFAULT '', `accountCreditsRemainingUsd` REAL, `paidUsageEnabled` INTEGER NOT NULL DEFAULT 0, `paidMaxSpendUsd` REAL NOT NULL DEFAULT 0.0, `paidSpentUsd` REAL NOT NULL DEFAULT 0.0, `paidPeriod` TEXT NOT NULL DEFAULT 'MONTHLY', `paidPerTaskLimitUsd` REAL NOT NULL DEFAULT 0.0, `paidHardCapSupportedByProvider` INTEGER NOT NULL DEFAULT 0, `rpmLimit` INTEGER, `rpdLimit` INTEGER, `tpmLimit` INTEGER, `tpdLimit` INTEGER, `monthlyRequestLimit` INTEGER, `monthlyTokenLimit` INTEGER, `quotaResetAt` INTEGER, PRIMARY KEY(`id`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `ai_api_keys` (`id` TEXT NOT NULL, `providerId` TEXT NOT NULL, `nickname` TEXT NOT NULL, `maskedHint` TEXT NOT NULL, `isEnabled` INTEGER NOT NULL, `healthStatus` TEXT NOT NULL, `lastSuccessAt` INTEGER, `lastError` TEXT, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_api_keys_providerId` ON `ai_api_keys` (`providerId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `ai_models` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `providerId` TEXT NOT NULL, `modelId` TEXT NOT NULL, `displayName` TEXT NOT NULL, `contextWindow` INTEGER, `supportsJsonMode` INTEGER NOT NULL, `supportsVision` INTEGER NOT NULL, `supportsTools` INTEGER NOT NULL, `supportsStreaming` INTEGER NOT NULL, `isFreeVerified` INTEGER NOT NULL, `isEnabled` INTEGER NOT NULL, `isDefault` INTEGER NOT NULL, `isDiscovered` INTEGER NOT NULL, `lastTestStatus` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `modelFamily` TEXT NOT NULL DEFAULT '', `maxOutputTokens` INTEGER, `inputPricePerMillionUsd` REAL, `outputPricePerMillionUsd` REAL, `freeTierEligible` INTEGER, `accountAccessStatus` TEXT NOT NULL DEFAULT 'UNKNOWN', `supportedEndpoint` TEXT NOT NULL DEFAULT '', `supportsAudio` INTEGER NOT NULL DEFAULT 0, `supportsEmbeddings` INTEGER NOT NULL DEFAULT 0, `supportsReasoning` INTEGER NOT NULL DEFAULT 0, `availabilityStatus` TEXT NOT NULL DEFAULT 'UNKNOWN_CHECKING', `statusReason` TEXT NOT NULL DEFAULT '', `paidUsageApproved` INTEGER NOT NULL DEFAULT 0, `paidMaxSpendUsd` REAL NOT NULL DEFAULT 0.0, `paidSpentUsd` REAL NOT NULL DEFAULT 0.0, `lastVerifiedAt` INTEGER, `capabilityTestSummary` TEXT NOT NULL DEFAULT '', `lastCheckedAt` INTEGER, `lastSuccessfulInferenceAt` INTEGER, `lastErrorCategory` TEXT NOT NULL DEFAULT '', `retryEligible` INTEGER NOT NULL DEFAULT 1, `successCount` INTEGER NOT NULL DEFAULT 0, `failureCount` INTEGER NOT NULL DEFAULT 0, `avgLatencyMs` INTEGER, `lastLatencyMs` INTEGER, `isChatCapable` INTEGER NOT NULL DEFAULT 1, FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_models_providerId` ON `ai_models` (`providerId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_models_providerId_modelId` ON `ai_models` (`providerId`, `modelId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `ai_chat_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `role` TEXT NOT NULL, `content` TEXT NOT NULL, `providerId` TEXT, `providerName` TEXT, `modelId` TEXT, `taskType` TEXT NOT NULL, `totalTokens` INTEGER, `createdAt` INTEGER NOT NULL)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `operational_knowledge` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `providerId` TEXT NOT NULL, `providerName` TEXT NOT NULL, `modelId` TEXT NOT NULL, `taskType` TEXT NOT NULL, `succeeded` INTEGER NOT NULL, `summary` TEXT NOT NULL, `failureReason` TEXT, `isUserVerified` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `errorCategory` TEXT NOT NULL DEFAULT '', `httpStatus` INTEGER, `safeErrorCode` TEXT NOT NULL DEFAULT '', `recoveryAction` TEXT NOT NULL DEFAULT '', `recoverySucceeded` INTEGER)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `ai_entitlements` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `providerId` TEXT NOT NULL, `planType` TEXT NOT NULL, `planName` TEXT NOT NULL, `verificationSource` TEXT NOT NULL, `verificationStatus` TEXT NOT NULL, `validFrom` INTEGER, `validUntil` INTEGER, `includedModelsCsv` TEXT NOT NULL, `includedUsageSummary` TEXT NOT NULL, `restrictionsNote` TEXT NOT NULL, `resetPeriod` TEXT NOT NULL, `creditsRemainingUsd` REAL, `spendLimitUsd` REAL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_entitlements_providerId` ON `ai_entitlements` (`providerId`)")
                db.execSQL("CREATE TABLE IF NOT EXISTS `ai_quota_usage` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `providerId` TEXT NOT NULL, `keyId` TEXT NOT NULL, `modelId` TEXT NOT NULL, `periodKey` TEXT NOT NULL, `taskType` TEXT NOT NULL, `requestCount` INTEGER NOT NULL, `promptTokens` INTEGER NOT NULL, `completionTokens` INTEGER NOT NULL, `totalTokens` INTEGER NOT NULL, `estimatedCostUsd` REAL NOT NULL, `providerRemainingRequests` INTEGER, `providerLimitRequests` INTEGER, `providerRemainingTokens` INTEGER, `providerLimitTokens` INTEGER, `resetAtMillis` INTEGER, `lastErrorCode` TEXT, `cooldownUntilMillis` INTEGER, `updatedAt` INTEGER NOT NULL)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_quota_usage_providerId_keyId_modelId_periodKey_taskType` ON `ai_quota_usage` (`providerId`, `keyId`, `modelId`, `periodKey`, `taskType`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_quota_usage_providerId` ON `ai_quota_usage` (`providerId`)")
                db.execSQL("INSERT INTO projects VALUES (5, 'Legacy v4 App', 'Kept safely', 'SQLite v4', 'IN_PROGRESS', 'MEDIUM', 1500, 1500)")
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        v4Helper.writableDatabase.close()
        v4Helper.close()

        val migratedDb = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .addMigrations(GyamaDatabase.MIGRATION_4_5, GyamaDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        try {
            assertEquals("Legacy v4 App", migratedDb.projectDao().getProjectById(5L)?.name)
            FreeResourceCatalog.seedIfNeeded(migratedDb.resourceRegisterDao())
            val registers = migratedDb.resourceRegisterDao().getAllResourcesSnapshot()
            assertTrue(registers.any { it.id == "ci_github_actions" })
            assertTrue(registers.any { it.id == "db_android_room" })
        } finally {
            migratedDb.close()
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun cloudBuildDelegationEnforcesHttpsSsrfAndRedactsPat() = runTest {
        val secretPat = "github_pat_TEST_SECRET_1234567890ABCDEF"
        val store = object : SecretKeyStore {
            private val m = mutableMapOf<String, String>()
            override fun isAvailable(): Boolean = true
            override fun putSecret(keyId: String, secret: String) { m[keyId] = secret }
            override fun getSecret(keyId: String): String? = m[keyId]
            override fun removeSecret(keyId: String) { m.remove(keyId) }
        }
        val keyManager = ApiKeyManager(store)
        val capturedUrls = mutableListOf<String>()

        val mockHttp = object : AiHttpClient {
            override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> {
                capturedUrls += url
                return Result.success(
                    AiHttpResponse(
                        200,
                        """{"workflow_runs":[{"id":99123,"status":"queued","conclusion":"","html_url":"https://github.com/myorg/myapp/actions/runs/99123"}]}"""
                    )
                )
            }

            override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> {
                capturedUrls += url
                return Result.success(AiHttpResponse(401, "Bad credentials $secretPat"))
            }
        }

        val engine = CloudBuildDelegationEngine(keyManager, mockHttp)
        // Missing PAT must report CONFIG_REQUIRED cleanly
        val unconfigured = engine.dispatchAndroidBuildWorkflow("myorg/myapp")
        assertEquals(CloudBuildState.CONFIG_REQUIRED, unconfigured.state)

        keyManager.saveKey(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID, secretPat).getOrThrow()

        // Malicious traversal / non-matching repo or branch or workflow must be blocked before any network call
        val badRepo = engine.dispatchAndroidBuildWorkflow("http://169.254.169.254/latest/meta-data")
        assertEquals(CloudBuildState.CONFIG_REQUIRED, badRepo.state)
        val badBranch = engine.dispatchAndroidBuildWorkflow("myorg/myapp", branchRef = "main/../../evil")
        assertEquals(CloudBuildState.CONFIG_REQUIRED, badBranch.state)
        val badWorkflow = engine.dispatchAndroidBuildWorkflow("myorg/myapp", workflowFile = "../../secret.sh")
        assertEquals(CloudBuildState.CONFIG_REQUIRED, badWorkflow.state)
        assertTrue(capturedUrls.isEmpty())

        // Error response echoing the PAT must be strictly redacted in summary
        val authErr = engine.dispatchAndroidBuildWorkflow("https://github.com/myorg/myapp.git")
        assertEquals(CloudBuildState.NETWORK_OR_AUTH_ERROR, authErr.state)
        assertFalse(authErr.summary.contains(secretPat))
        assertTrue(capturedUrls.all { it.startsWith("https://api.github.com/") })
    }

    @Test
    fun ownerAcceptCannotBypassRateLimitCooldownOrPaidSpendCap() {
        val now = 2_000_000_000L
        val store = object : SecretKeyStore {
            private val m = mutableMapOf("key_owner_test" to "sk_owner_test_value_123456")
            override fun isAvailable(): Boolean = true
            override fun putSecret(keyId: String, secret: String) { m[keyId] = secret }
            override fun getSecret(keyId: String): String? = m[keyId]
            override fun removeSecret(keyId: String) { m.remove(keyId) }
        }
        val keyManager = ApiKeyManager(store)
        val routingEngine = AiRoutingEngine(ProviderAdapterRegistry.default(), keyManager)

        val provider = AiProviderEntity(
            id = "openai",
            displayName = "OpenAI",
            isBuiltIn = true,
            officialWebsiteUrl = "https://openai.com",
            officialDocsUrl = "https://platform.openai.com/docs",
            apiKeyPageUrl = "https://platform.openai.com/api-keys",
            baseUrl = "https://api.openai.com/v1",
            modelsEndpoint = "/models",
            apiFormat = ApiFormat.OPENAI_COMPATIBLE,
            authType = AuthType.BEARER_TOKEN,
            freeTierStatus = FreeTierStatus.PAID_ONLY,
            isEnabled = true,
            priorityOrder = 10,
            paidUsageEnabled = true,
            paidMaxSpendUsd = 1.0,
            paidSpentUsd = 0.99,
            paidPerTaskLimitUsd = 0.001
        )
        val key = AiApiKeyEntity(
            id = "key_owner_test",
            providerId = "openai",
            nickname = "Test",
            maskedHint = "••••3456",
            isEnabled = true,
            healthStatus = ProviderHealthStatus.CONNECTED
        )
        val ownerMeta = ModelRegistrationProfileCodec.withOwnerAcceptance(
            existingSummary = "",
            accepted = true,
            ownerName = "Kalpesh (Owner)"
        )
        assertEquals("Kalpesh (Owner)", ModelRegistrationProfileCodec.ownerAcceptedBy(ownerMeta))
        val ownerModel = AiModelEntity(
            id = 1L,
            providerId = "openai",
            modelId = "gpt-4o",
            displayName = "GPT-4o",
            isEnabled = true,
            isDiscovered = true,
            inputPricePerMillionUsd = 5.0,
            outputPricePerMillionUsd = 15.0,
            capabilityTestSummary = ownerMeta,
            paidUsageApproved = true,
            paidMaxSpendUsd = 1.0,
            paidSpentUsd = 0.99
        )

        // 1) Active cooldown on owner-accepted model must block auto-routing (never bypass 429 cooldown)
        val cooledEval = ModelPolicyEngine.evaluateModel(
            provider = provider,
            model = ownerModel,
            usageRecords = listOf(
                AiQuotaUsageEntity(
                    providerId = "openai",
                    keyId = "key_owner_test",
                    modelId = "gpt-4o",
                    periodKey = "2026-12-05",
                    lastErrorCode = "429 RATE_LIMITED",
                    cooldownUntilMillis = now + 60_000L,
                    updatedAt = now
                )
            ),
            nowMillis = now
        )
        assertEquals(ModelAvailabilityStatus.RATE_LIMITED, cooledEval.status)
        assertFalse(cooledEval.eligibleForAutoRouting)

        // 2) Owner acceptance must NEVER bypass allowBillableExecution = false
        val deniedByRequestFlag = routingEngine.buildCandidates(
            providers = listOf(provider.copy(paidSpentUsd = 0.0, paidPerTaskLimitUsd = 0.5)),
            keys = listOf(key),
            models = listOf(ownerModel.copy(paidSpentUsd = 0.0)),
            request = AiRequest(prompt = "Build app", taskType = AiTaskType.PROJECT_PLANNING, allowBillableExecution = false),
            nowMillis = now
        )
        assertTrue(
            "Owner-accepted billable model must be blocked when allowBillableExecution = false",
            deniedByRequestFlag.isEmpty()
        )

        // 3) Zero spend cap (paidMaxSpendUsd <= 0.0) must block billable execution even with allowBillableExecution = true
        val zeroCapBlocked = routingEngine.buildCandidates(
            providers = listOf(provider.copy(paidMaxSpendUsd = 0.0, paidSpentUsd = 0.0)),
            keys = listOf(key),
            models = listOf(ownerModel.copy(paidMaxSpendUsd = 0.0, paidSpentUsd = 0.0)),
            request = AiRequest(prompt = "Build app", taskType = AiTaskType.PROJECT_PLANNING, allowBillableExecution = true),
            nowMillis = now
        )
        assertTrue(
            "Billable model with paidMaxSpendUsd <= 0.0 must never be allowed",
            zeroCapBlocked.isEmpty()
        )

        // 4) Even with no cooldown, exhausted spend cap on a billable owner-accepted model must block routing
        val candidatesAfterCap = routingEngine.buildCandidates(
            providers = listOf(provider),
            keys = listOf(key),
            models = listOf(ownerModel),
            request = AiRequest(prompt = "Build app", taskType = AiTaskType.PROJECT_PLANNING, allowBillableExecution = true),
            nowMillis = now
        )
        assertTrue(
            "Owner-accepted billable model over spend cap must be excluded from auto-routing",
            candidatesAfterCap.isEmpty()
        )
    }

    @Test
    fun freeResourceCatalogNeverMarksRemoteResourcesVerifiedFreeWithoutScopedRemoteProbe() = runTest {
        val db = Room.inMemoryDatabaseBuilder(context, GyamaDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val store = object : SecretKeyStore {
            private val m = mutableMapOf<String, String>()
            override fun isAvailable(): Boolean = true
            override fun putSecret(keyId: String, secret: String) { m[keyId] = secret }
            override fun getSecret(keyId: String): String? = m[keyId]
            override fun removeSecret(keyId: String) { m.remove(keyId) }
        }
        val keyManager = ApiKeyManager(store)
        try {
            keyManager.saveKey(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID, "ghp_valid_format_pat_1234567890").getOrThrow()

            // 1. Key presence alone during seedIfNeeded or offline refresh must NEVER produce VERIFIED_FREE
            FreeResourceCatalog.seedIfNeeded(db.resourceRegisterDao(), keyManager)
            val afterSeed = db.resourceRegisterDao().getAllResourcesSnapshot().associateBy { it.id }
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterSeed["ci_github_actions"]?.status)
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterSeed["host_github_pages"]?.status)
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterSeed["dist_github_releases"]?.status)
            // On-device local open-source tools stay VERIFIED_FREE legitimately
            assertEquals(ResourceConnectionState.VERIFIED_FREE.name, afterSeed["db_android_room"]?.status)

            val afterOfflineRefresh = FreeResourceCatalog.refreshCatalogStatuses(
                dao = db.resourceRegisterDao(),
                apiKeyManager = keyManager,
                probeRemoteReachability = false
            ).associateBy { it.id }
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterOfflineRefresh["ci_github_actions"]?.status)
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterOfflineRefresh["host_github_pages"]?.status)
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterOfflineRefresh["dist_github_releases"]?.status)

            // 2. Unauthorized or unauthenticated (limit=60) or insufficient-scope GitHub probes must remain CONFIG_REQUIRED
            var currentProbeResponse = AiHttpResponse(401, """{"message":"Bad credentials"}""")
            val mockHttp = object : AiHttpClient {
                override suspend fun get(url: String, headers: Map<String, String>): Result<AiHttpResponse> =
                    Result.success(currentProbeResponse)

                override suspend fun postJson(url: String, headers: Map<String, String>, jsonBody: String): Result<AiHttpResponse> =
                    Result.failure(UnsupportedOperationException("Unused"))
            }

            val after401 = FreeResourceCatalog.refreshCatalogStatuses(
                dao = db.resourceRegisterDao(),
                apiKeyManager = keyManager,
                httpClient = mockHttp,
                probeRemoteReachability = true
            ).associateBy { it.id }
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, after401["ci_github_actions"]?.status)

            currentProbeResponse = AiHttpResponse(
                200,
                """{"rate":{"limit":60,"remaining":59}}""",
                headers = mapOf("x-ratelimit-limit" to "60")
            )
            val afterUnauth60 = FreeResourceCatalog.refreshCatalogStatuses(
                dao = db.resourceRegisterDao(),
                apiKeyManager = keyManager,
                httpClient = mockHttp,
                probeRemoteReachability = true
            ).associateBy { it.id }
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterUnauth60["ci_github_actions"]?.status)

            currentProbeResponse = AiHttpResponse(
                200,
                """{"rate":{"limit":5000,"remaining":4999}}""",
                headers = mapOf("x-ratelimit-limit" to "5000", "x-oauth-scopes" to "public_repo")
            )
            val afterPublicRepoOnly = FreeResourceCatalog.refreshCatalogStatuses(
                dao = db.resourceRegisterDao(),
                apiKeyManager = keyManager,
                httpClient = mockHttp,
                probeRemoteReachability = true
            ).associateBy { it.id }
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterPublicRepoOnly["ci_github_actions"]?.status)
            assertEquals(ResourceConnectionState.VERIFIED_FREE.name, afterPublicRepoOnly["host_github_pages"]?.status)
            assertEquals(ResourceConnectionState.VERIFIED_FREE.name, afterPublicRepoOnly["dist_github_releases"]?.status)

            // 3. Full scoped probe marks VERIFIED_FREE and deleting PAT resets to CONFIG_REQUIRED
            currentProbeResponse = AiHttpResponse(
                200,
                """{"rate":{"limit":5000,"remaining":4998}}""",
                headers = mapOf("x-ratelimit-limit" to "5000", "x-oauth-scopes" to "repo, workflow")
            )
            val afterFullScope = FreeResourceCatalog.refreshCatalogStatuses(
                dao = db.resourceRegisterDao(),
                apiKeyManager = keyManager,
                httpClient = mockHttp,
                probeRemoteReachability = true
            ).associateBy { it.id }
            assertEquals(ResourceConnectionState.VERIFIED_FREE.name, afterFullScope["ci_github_actions"]?.status)

            keyManager.deleteKey(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID)
            val afterDelete = FreeResourceCatalog.refreshCatalogStatuses(
                dao = db.resourceRegisterDao(),
                apiKeyManager = keyManager,
                httpClient = mockHttp,
                probeRemoteReachability = false
            ).associateBy { it.id }
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterDelete["ci_github_actions"]?.status)
            assertEquals(ResourceConnectionState.CONFIG_REQUIRED.name, afterDelete["host_github_pages"]?.status)
        } finally {
            db.close()
        }
    }
}
