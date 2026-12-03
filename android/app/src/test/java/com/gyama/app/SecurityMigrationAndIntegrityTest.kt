package com.gyama.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.AiHttpResponse
import com.gyama.app.core.ai.ProviderAdapterRegistry
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.export.BackupJsonBuilder
import com.gyama.app.core.export.MarkdownSpecBuilder
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.SecretKeyStore
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.ProjectEntity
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

        // Step 2: Open with Room v2 + MIGRATION_1_2
        val migratedDb = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .addMigrations(GyamaDatabase.MIGRATION_1_2)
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
}
