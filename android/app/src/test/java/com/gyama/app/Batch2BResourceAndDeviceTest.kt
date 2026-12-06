package com.gyama.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.gyama.app.core.device.DeviceHardwareProfiler
import com.gyama.app.core.device.HardwareSnapshot
import com.gyama.app.core.device.ResourceEnvironmentSnapshot
import com.gyama.app.core.device.ToolDiscoveryRegistry
import com.gyama.app.core.device.ToolInstallStatus
import com.gyama.app.core.device.ToolPlatformScope
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.factory.AndroidNativeBuildRunner
import com.gyama.app.core.factory.AndroidNativeBuildResult
import com.gyama.app.core.factory.AndroidToolchainStatus
import com.gyama.app.core.future.CustomResourceDraft
import com.gyama.app.core.future.CustomResourceValidator
import com.gyama.app.core.future.DeliveryCapabilityKind
import com.gyama.app.core.future.DeliveryCapabilityLevel
import com.gyama.app.core.future.DeliveryCapabilityResolver
import com.gyama.app.core.future.FreeResourceCatalog
import com.gyama.app.core.future.GeneralResourceGroup
import com.gyama.app.core.future.GeneralResourceHealthService
import com.gyama.app.core.future.LocalDeviceResources
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.SecretKeyStore
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.local.entity.GeneralResourceState
import com.gyama.app.data.local.entity.ResourceRegisterCategory
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.data.local.entity.ResourceTierPolicy
import com.gyama.app.data.local.entity.ResourceVerificationStatus
import com.gyama.app.data.repository.AiProviderRepository
import com.gyama.app.data.repository.GyamaRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
class Batch2BResourceAndDeviceTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() = Unit

    // ---------- helpers ----------

    private fun memoryStore() = object : SecretKeyStore {
        private val map = mutableMapOf<String, String>()
        override fun isAvailable(): Boolean = true
        override fun putSecret(keyId: String, secret: String) { map[keyId] = secret }
        override fun getSecret(keyId: String): String? = map[keyId]
        override fun removeSecret(keyId: String) { map.remove(keyId) }
    }

    private fun inMemoryDb(): GyamaDatabase {
        val direct = Executor(Runnable::run)
        return Room.inMemoryDatabaseBuilder(context, GyamaDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor(direct)
            .setTransactionExecutor(direct)
            .build()
    }

    private fun environment(
        now: Long,
        toolchainAvailable: Boolean = false,
        toolchainMissing: List<String> = listOf("JDK 17 (JAVA_HOME)", "Android SDK (ANDROID_HOME)")
    ): ResourceEnvironmentSnapshot {
        val hardware = HardwareSnapshot(
            totalStorageBytes = 64L * 1024 * 1024 * 1024,
            availableStorageBytes = 32L * 1024 * 1024 * 1024,
            totalRamBytes = 8L * 1024 * 1024 * 1024,
            availableRamBytes = 4L * 1024 * 1024 * 1024,
            isLowMemory = false,
            cpuCoreCount = 8,
            supportedAbis = listOf("arm64-v8a"),
            sdkInt = 34,
            androidRelease = "14",
            batteryPercent = 76,
            batteryCharging = false,
            thermalStatus = "NONE",
            networkConnected = true,
            networkMetered = false,
            networkTransport = "Wi-Fi",
            capturedAtMillis = now
        )
        return ResourceEnvironmentSnapshot(
            hardware = hardware,
            tools = emptyList(),
            deliveryCapabilities = DeliveryCapabilityResolver.resolve(
                toolchainAvailable = toolchainAvailable,
                missingComponents = toolchainMissing
            ),
            toolchainAvailable = toolchainAvailable,
            toolchainMissingComponents = if (toolchainAvailable) emptyList() else toolchainMissing,
            capturedAtMillis = now
        )
    }

    private fun resource(
        id: String = "remote_test",
        state: GeneralResourceState = GeneralResourceState.NOT_CONNECTED,
        tier: ResourceTierPolicy = ResourceTierPolicy.FREE_TIER,
        status: String = "NOT_CONNECTED",
        isCustom: Boolean = false,
        expiresAt: Long? = null,
        quotaRemaining: Long? = null,
        quotaLimit: Long? = null,
        quotaResetAt: Long? = null,
        lastCheckedAt: Long? = null,
        platformScope: String = "REMOTE_SERVICE"
    ) = ResourceRegisterEntity(
        id = id,
        category = ResourceRegisterCategory.AUTH_DOMAINS_SECRETS.name,
        providerName = "Test Resource $id",
        serviceType = "Test",
        tierPolicy = tier.name,
        status = status,
        endpointUrl = "https://example.com",
        freeLimitSummary = "Free tier",
        lastCheckedAt = lastCheckedAt,
        state = state.name,
        verificationStatus = ResourceVerificationStatus.UNVERIFIED.name,
        isVerified = false,
        expiresAt = expiresAt,
        quotaLimit = quotaLimit,
        quotaRemaining = quotaRemaining,
        quotaResetAt = quotaResetAt,
        isCustom = isCustom,
        platformScope = platformScope
    )

    // ---------- 1. Room v5 -> v6 migration & user data preservation ----------

    @Test
    fun roomMigrationFromV5ToV6PreservesExistingResourcesAndAddsGeneralFields() = runTest {
        val dbName = "gyama_v5_v6_${System.nanoTime()}.db"
        context.deleteDatabase(dbName)

        val v5Helper = object : SQLiteOpenHelper(context, dbName, null, 5) {
            override fun onCreate(db: SQLiteDatabase) {
                createV5Schema(db)
                db.execSQL(
                    "INSERT INTO projects (id, name, description, requirements, status, priority, createdAt, updatedAt) " +
                        "VALUES (1, 'ज्ञानमा प्रोजेक्ट', 'जुने वर्णन', 'Offline Room', 'IN_PROGRESS', 'HIGH', 1000, 1000)"
                )
                db.execSQL(
                    "INSERT INTO tasks (id, projectId, title, notes, status, createdAt, updatedAt) " +
                        "VALUES (10, 1, 'पहिली पायरी', 'नोंद', 'DONE', 1000, 1000)"
                )
                db.execSQL(
                    "INSERT INTO resource_registers (id, category, providerName, serviceType, tierPolicy, status, endpointUrl, freeLimitSummary, lastCheckedAt) " +
                        "VALUES ('dist_local_zip_apk', 'MONITORING_DISTRIBUTION', 'GYAMA Local ZIP & APK Verifier', 'On-Device SHA-256 Packaging & Audit', " +
                        "'OPEN_SOURCE', 'VERIFIED_FREE', 'https://developer.android.com/tools/apksigner', 'Verified ZIP deliverables', 2000)"
                )
                db.execSQL(
                    "INSERT INTO resource_registers (id, category, providerName, serviceType, tierPolicy, status, endpointUrl, freeLimitSummary, lastCheckedAt) " +
                        "VALUES ('user_saved_resource', 'DATABASE_STORAGE', 'My Saved Free DB', 'User saved database', " +
                        "'FREE_TIER', 'NOT_CONNECTED', 'https://example.com/db', 'Free tier', NULL)"
                )
            }

            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        v5Helper.writableDatabase.close()
        v5Helper.close()

        val migrated = Room.databaseBuilder(context, GyamaDatabase::class.java, dbName)
            .addMigrations(GyamaDatabase.MIGRATION_4_5, GyamaDatabase.MIGRATION_5_6)
            .allowMainThreadQueries()
            .build()

        try {
            // Existing user data preserved
            val projects = migrated.projectDao().getAllProjectsSnapshot()
            assertEquals(1, projects.size)
            assertEquals("ज्ञानमा प्रोजेक्ट", projects.first().name)
            val tasks = migrated.taskDao().getAllTasksSnapshot()
            assertEquals(1, tasks.size)
            assertEquals("पहिली पायरी", tasks.first().title)
            assertEquals("DONE", tasks.first().status.name)

            val resources = migrated.resourceRegisterDao().getAllResourcesSnapshot()
            assertEquals(2, resources.size)

            val zip = resources.first { it.id == "dist_local_zip_apk" }
            assertEquals(
                "Legacy ZIP row must be honestly re-labelled (ZIP export, not APK build)",
                "GYAMA Local Source ZIP Export",
                zip.providerName
            )
            assertTrue(zip.capabilitiesCsv.contains("SOURCE_ZIP_EXPORT"))
            assertFalse(
                "ZIP entry must not expose an APK build capability",
                zip.capabilitiesCsv.contains("ANDROID_APK_BUILD")
            )
            assertEquals(GeneralResourceState.VERIFIED_FREE.name, zip.state)
            assertEquals(ResourceVerificationStatus.VERIFIED.name, zip.verificationStatus)
            assertTrue(zip.isVerified)
            assertEquals(2000L, zip.lastVerifiedAt)
            assertNull(zip.lastHealthCheckAt)
            assertEquals(0L, zip.createdAt)

            val userRow = resources.first { it.id == "user_saved_resource" }
            assertEquals(GeneralResourceState.NOT_CONNECTED.name, userRow.state)
            assertEquals(ResourceVerificationStatus.UNVERIFIED.name, userRow.verificationStatus)
            assertFalse(userRow.isVerified)
            assertEquals("My Saved Free DB", userRow.providerName)
            assertFalse(userRow.isCustom)
            assertEquals("ANDROID_LOCAL", userRow.platformScope)
        } finally {
            migrated.close()
            context.deleteDatabase(dbName)
        }
    }

    // ---------- 2. Custom resource CRUD ----------

    @Test
    fun customResourceCreateUpdateDeleteIsSafeAndNeverAutoVerified() = runTest {
        val db = inMemoryDb()
        val repo = GyamaRepository(db, BackupExporter(context))
        try {
            val create = repo.createCustomResource(
                CustomResourceDraft(
                    name = "My Free Tier API",
                    category = ResourceRegisterCategory.AUTH_DOMAINS_SECRETS.name,
                    serviceType = "Free auth tier",
                    endpointUrl = "https://example.com/api",
                    freeTierConditions = "1,000 free calls/month per official docs",
                    capabilities = listOf("AUTH", "TOKENS"),
                    quotaLimit = 1000,
                    quotaRemaining = 1000
                )
            )
            val id = create.getOrThrow()
            assertTrue(id.startsWith("custom_"))

            val created = db.resourceRegisterDao().getCustomResourceById(id)
            assertNotNull(created)
            assertTrue(created!!.isCustom)
            assertFalse("A user-declared resource must never be pre-verified", created.isVerified)
            assertEquals(ResourceVerificationStatus.UNVERIFIED.name, created.verificationStatus)
            assertEquals(1000L, created.quotaLimit)

            val update = repo.updateCustomResource(
                CustomResourceDraft(
                    id = id,
                    name = "My Free Tier API (edited)",
                    category = ResourceRegisterCategory.AUTH_DOMAINS_SECRETS.name,
                    endpointUrl = "https://example.com/api",
                    quotaLimit = 2000
                )
            )
            assertTrue(update.isSuccess)
            val edited = db.resourceRegisterDao().getCustomResourceById(id)!!
            assertEquals("My Free Tier API (edited)", edited.providerName)
            assertEquals(2000L, edited.quotaLimit)
            assertFalse(edited.isVerified)

            // Built-in rows are not deletable through the custom CRUD path.
            FreeResourceCatalog.seedIfNeeded(db.resourceRegisterDao(), ApiKeyManager(memoryStore()))
            val builtInDelete = repo.deleteCustomResource("dist_local_zip_apk")
            assertTrue(builtInDelete.isFailure)
            assertNotNull(db.resourceRegisterDao().getResourceById("dist_local_zip_apk"))

            assertTrue(repo.deleteCustomResource(id).isSuccess)
            assertNull(db.resourceRegisterDao().getCustomResourceById(id))
        } finally {
            db.close()
        }
    }

    @Test
    fun customResourceValidationRejectsSecretsInsecureEndpointsAndBadCategories() {
        val withSecret = CustomResourceDraft(name = "Leaky", notes = "token ghp_abcdefghijklmnopqrstuvwx")
        assertEquals(
            "SECRET_DETECTED",
            CustomResourceValidator.validate(withSecret).error?.name
        )
        val insecure = CustomResourceDraft(name = "Plain", endpointUrl = "http://example.com")
        assertEquals("INVALID_ENDPOINT", CustomResourceValidator.validate(insecure).error?.name)
        val badCategory = CustomResourceDraft(name = "Cat", category = "NOT_A_CATEGORY")
        assertEquals("INVALID_CATEGORY", CustomResourceValidator.validate(badCategory).error?.name)
        val valid = CustomResourceDraft(name = "Valid", endpointUrl = "https://example.com")
        assertTrue(CustomResourceValidator.validate(valid).isValid)
    }

    // ---------- 3. Resource status transitions ----------

    @Test
    fun resourceStateTransitionsRespectExpiryQuotaAndZeroCost() {
        val now = 10_000_000L
        val env = environment(now)

        val expired = GeneralResourceHealthService.transition(
            resource(expiresAt = now - 1),
            env,
            hasVerifiedPat = false,
            now = now
        )
        assertEquals(GeneralResourceState.EXPIRED.name, expired.state)
        assertFalse(expired.isVerified)
        assertEquals(ResourceVerificationStatus.FAILED.name, expired.verificationStatus)

        val exhaustedBeforeReset = GeneralResourceHealthService.transition(
            resource(
                state = GeneralResourceState.QUOTA_EXHAUSTED,
                quotaLimit = 100,
                quotaRemaining = 0,
                quotaResetAt = now + 60_000
            ),
            env,
            hasVerifiedPat = false,
            now = now
        )
        assertEquals(GeneralResourceState.QUOTA_EXHAUSTED.name, exhaustedBeforeReset.state)
        assertEquals("Must not be re-tried before the known reset time", 0L, exhaustedBeforeReset.quotaRemaining)

        val resetPassed = GeneralResourceHealthService.transition(
            resource(
                state = GeneralResourceState.QUOTA_EXHAUSTED,
                quotaLimit = 100,
                quotaRemaining = 0,
                quotaResetAt = now - 1
            ),
            env,
            hasVerifiedPat = false,
            now = now
        )
        assertEquals(GeneralResourceState.NOT_CONNECTED.name, resetPassed.state)
        assertEquals(100L, resetPassed.quotaRemaining)

        val paid = GeneralResourceHealthService.transition(
            resource(tier = ResourceTierPolicy.PAID, status = "VERIFIED_FREE"),
            env,
            hasVerifiedPat = true,
            now = now
        )
        assertEquals(GeneralResourceState.UNAVAILABLE.name, paid.state)
        assertFalse(paid.isVerified)
        assertTrue(paid.lastError.orEmpty().contains("zero-cost"))

        val custom = GeneralResourceHealthService.transition(
            resource(id = "custom_x", isCustom = true, state = GeneralResourceState.UNKNOWN),
            env,
            hasVerifiedPat = false,
            now = now
        )
        assertEquals(GeneralResourceState.UNKNOWN.name, custom.state)
        assertFalse(custom.isVerified)

        // A remote resource only stays verified when a scoped remote verification exists.
        val unverifiedRemote = GeneralResourceHealthService.transition(
            resource(status = "VERIFIED_FREE", lastCheckedAt = 5000),
            env,
            hasVerifiedPat = false,
            now = now
        )
        assertEquals(GeneralResourceState.NOT_CONNECTED.name, unverifiedRemote.state)
        assertFalse(unverifiedRemote.isVerified)

        val verifiedRemote = GeneralResourceHealthService.transition(
            resource(status = "VERIFIED_FREE", lastCheckedAt = 5000),
            env,
            hasVerifiedPat = true,
            now = now
        )
        assertEquals(GeneralResourceState.VERIFIED_FREE.name, verifiedRemote.state)
        assertTrue(verifiedRemote.isVerified)
        assertEquals(5000L, verifiedRemote.lastVerifiedAt)
    }

    @Test
    fun healthRefreshSeedsHardwareResourcesAndRecordedCheckTimeWithoutNetwork() = runTest {
        val db = inMemoryDb()
        val now = 20_000_000L
        try {
            val report = GeneralResourceHealthService.refresh(
                dao = db.resourceRegisterDao(),
                environment = environment(now),
                apiKeyManager = null,
                now = now
            )
            assertEquals("Local refresh must never attempt remote probes", 0, report.remoteProbesAttempted)
            assertTrue(report.errors.isEmpty())

            val resources = report.resources.associateBy { it.id }
            LocalDeviceResources.ids.forEach { id ->
                val local = resources[id]
                assertNotNull("Missing on-device resource $id", local)
                assertEquals(now, local!!.lastHealthCheckAt)
                assertTrue(local.isVerified)
            }
            val storage = resources[LocalDeviceResources.STORAGE_ID]!!
            assertTrue(storage.capacitySummary.contains("GB"))
            assertEquals(GeneralResourceState.AVAILABLE.name, storage.state)

            val apkBuild = resources[GeneralResourceHealthService.APK_BUILD_RESOURCE_ID]!!
            assertEquals(GeneralResourceState.UNAVAILABLE.name, apkBuild.state)
            assertFalse(apkBuild.isVerified)
            assertTrue(apkBuild.lastError.orEmpty().contains("not detected"))

            val zip = resources[GeneralResourceHealthService.ZIP_EXPORT_RESOURCE_ID]!!
            assertEquals(GeneralResourceState.VERIFIED_FREE.name, zip.state)
            assertTrue(zip.capabilitiesCsv.contains("SOURCE_ZIP_EXPORT"))
            assertFalse(zip.capabilitiesCsv.contains("ANDROID_APK_BUILD"))

            val github = resources["ci_github_actions"]!!
            assertEquals(GeneralResourceState.WAITING_FOR_FREE_RESOURCE.name, github.state)
            assertFalse(github.isVerified)
        } finally {
            db.close()
        }
    }

    @Test
    fun apkBuildCapabilityIsDetectedWhenToolchainIsPresent() = runTest {
        val db = inMemoryDb()
        val now = 30_000_000L
        try {
            val report = GeneralResourceHealthService.refresh(
                dao = db.resourceRegisterDao(),
                environment = environment(now, toolchainAvailable = true, toolchainMissing = emptyList()),
                apiKeyManager = null,
                now = now
            )
            val apkBuild = report.resources.first { it.id == GeneralResourceHealthService.APK_BUILD_RESOURCE_ID }
            assertEquals(GeneralResourceState.AVAILABLE.name, apkBuild.state)
            assertTrue(apkBuild.isVerified)
            assertEquals(now, apkBuild.lastVerifiedAt)
            assertNull(apkBuild.lastError)
        } finally {
            db.close()
        }
    }

    // ---------- 4. Hardware profiler ----------

    @Test
    fun hardwareProfilerReportsMeasuredValuesAndNeverInventsUnavailableOnes() {
        val snapshot = DeviceHardwareProfiler(context).capture()
        assertTrue("CPU core count must be measured", (snapshot.cpuCoreCount ?: 0) > 0)
        assertEquals(34, snapshot.sdkInt)
        // Robolectric's shadow filesystem may report 0 bytes; the profiler must then stay
        // honest (null / 0) instead of inventing a capacity.
        assertTrue((snapshot.totalStorageBytes ?: 0L) >= 0L)
        if (snapshot.totalStorageBytes == null) {
            assertTrue(snapshot.unsupportedReasons.isNotEmpty())
        }
        assertNotNull(snapshot.supportedAbis)
        // Values that cannot be read stay null instead of being fabricated.
        if (snapshot.batteryPercent != null) {
            assertTrue(snapshot.batteryPercent in 0..100)
        }
        assertTrue(snapshot.capturedAtMillis > 0L)
        assertTrue(snapshot.storageSummary().isNotBlank())
        assertTrue(snapshot.memorySummary().isNotBlank())
    }

    @Test
    @Config(sdk = [26])
    fun hardwareProfilerReportsThermalUnsupportedBelowApi29() {
        val snapshot = DeviceHardwareProfiler(context).capture()
        assertNull("Thermal status must be unsupported below API 29", snapshot.thermalStatus)
        assertTrue(
            snapshot.unsupportedReasons.any { it.contains("Thermal status requires Android 10") }
        )
    }

    // ---------- 5. Tool detection & platform isolation ----------

    private class FakeRunner(private val status: AndroidToolchainStatus) : AndroidNativeBuildRunner {
        override fun detectToolchain(projectDir: File?): AndroidToolchainStatus = status
        override fun buildAndVerify(
            projectDir: File,
            expectedApplicationId: String,
            expectedRunId: String,
            skipRealBuildIfBlocked: Boolean
        ): AndroidNativeBuildResult = error("Not used in tool detection tests")
    }

    @Test
    fun toolRegistryNeverClaimsHostOnlyToolsInstalledOnAndroid() {
        val unavailable = AndroidToolchainStatus(
            available = false,
            missingComponents = listOf("JDK 17", "Android SDK", "Gradle Toolchain")
        )
        val tools = ToolDiscoveryRegistry(
            buildRunner = FakeRunner(unavailable),
            isAndroidDeviceRuntime = true,
            webViewPackageProvider = { "com.google.android.webview" to "120.0.0" }
        ).detect(now = 1000L).associateBy { it.id }

        assertEquals(11, tools.size)
        assertEquals(ToolInstallStatus.NOT_INSTALLED, tools["jdk17"]!!.status)
        assertEquals(ToolInstallStatus.NOT_INSTALLED, tools["android_sdk"]!!.status)
        assertEquals(ToolInstallStatus.NOT_INSTALLED, tools["gradle"]!!.status)
        assertEquals(ToolInstallStatus.NOT_INSTALLED, tools["aapt2"]!!.status)
        assertEquals(ToolInstallStatus.NOT_INSTALLED, tools["adb"]!!.status)
        assertEquals(ToolInstallStatus.UNKNOWN, tools["git"]!!.status)
        assertEquals(ToolInstallStatus.UNKNOWN, tools["node"]!!.status)
        assertEquals(ToolInstallStatus.UNKNOWN, tools["npm"]!!.status)
        assertEquals(ToolInstallStatus.UNKNOWN, tools["python"]!!.status)
        assertEquals(ToolInstallStatus.UNKNOWN, tools["docker"]!!.status)

        tools.values.filter { it.id != "android_webview" }.forEach { tool ->
            assertEquals(
                "Host-only tool ${tool.id} must be tagged HOST_ONLY",
                ToolPlatformScope.HOST_ONLY,
                tool.platformScope
            )
        }
        val webView = tools["android_webview"]!!
        assertEquals(ToolInstallStatus.INSTALLED, webView.status)
        assertEquals(ToolPlatformScope.ANDROID_RUNTIME, webView.platformScope)
        assertEquals("120.0.0", webView.detectedVersion)
        assertEquals(1000L, webView.lastVerifiedAtMillis)
    }

    @Test
    fun toolRegistryDetectsHostToolchainOnlyWhenReportedAvailable() {
        val available = AndroidToolchainStatus(
            available = true,
            javaHome = "/opt/jdk17",
            androidHome = "/opt/android-sdk",
            gradleExecutable = "/opt/android-sdk/gradle",
            aapt2Executable = "/opt/android-sdk/build-tools/35.0.0/aapt2",
            adbExecutable = "/opt/android-sdk/platform-tools/adb"
        )
        val tools = ToolDiscoveryRegistry(
            buildRunner = FakeRunner(available),
            isAndroidDeviceRuntime = false,
            webViewPackageProvider = { null }
        ).detect(now = 2000L).associateBy { it.id }

        assertEquals(ToolInstallStatus.INSTALLED, tools["jdk17"]!!.status)
        assertEquals(ToolInstallStatus.INSTALLED, tools["android_sdk"]!!.status)
        assertEquals(ToolInstallStatus.INSTALLED, tools["gradle"]!!.status)
        assertEquals(ToolInstallStatus.INSTALLED, tools["aapt2"]!!.status)
        assertEquals(ToolInstallStatus.INSTALLED, tools["adb"]!!.status)
        // Shell-only tools are never asserted as installed.
        assertEquals(ToolInstallStatus.UNKNOWN, tools["git"]!!.status)
        assertEquals(ToolInstallStatus.UNKNOWN, tools["docker"]!!.status)
    }

    // ---------- 6. ZIP export versus APK build ----------

    @Test
    fun deliveryCapabilitiesSeparateZipExportFromApkBuild() {
        val blocked = DeliveryCapabilityResolver.resolve(
            toolchainAvailable = false,
            missingComponents = listOf("JDK 17 (JAVA_HOME)", "Android SDK (ANDROID_HOME)")
        ).associateBy { it.kind }

        assertEquals(DeliveryCapabilityLevel.AVAILABLE, blocked[DeliveryCapabilityKind.SOURCE_ZIP_EXPORT]!!.level)
        assertEquals(DeliveryCapabilityLevel.AVAILABLE, blocked[DeliveryCapabilityKind.WEB_PROJECT_PACKAGING]!!.level)
        assertEquals(
            DeliveryCapabilityLevel.BLOCKED_MISSING_TOOLCHAIN,
            blocked[DeliveryCapabilityKind.ANDROID_APK_BUILD]!!.level
        )
        assertTrue(
            blocked[DeliveryCapabilityKind.ANDROID_APK_BUILD]!!
                .requiredEnvironment.contains("GitHub Actions free runner")
        )
        assertEquals(DeliveryCapabilityLevel.AVAILABLE, blocked[DeliveryCapabilityKind.APK_VERIFICATION]!!.level)
        assertFalse(blocked[DeliveryCapabilityKind.ANDROID_APK_BUILD]!!.isUsable())

        val ready = DeliveryCapabilityResolver.resolve(toolchainAvailable = true).associateBy { it.kind }
        assertEquals(DeliveryCapabilityLevel.AVAILABLE, ready[DeliveryCapabilityKind.ANDROID_APK_BUILD]!!.level)
    }

    @Test
    fun catalogExposesHonestZipAndApkEntries() {
        val entries = FreeResourceCatalog.builtInEntries(now = 1000L).associateBy { it.id }
        val zip = entries["dist_local_zip_apk"]!!
        assertEquals("GYAMA Local Source ZIP Export", zip.providerName)
        assertFalse(zip.serviceType.contains("APK Verifier"))
        assertFalse(zip.capabilitiesCsv.contains("ANDROID_APK_BUILD"))
        assertTrue(zip.capacitySummary.contains("not an APK build capability"))

        val apk = entries["build_android_apk_local"]!!
        assertEquals(GeneralResourceState.UNAVAILABLE.name, apk.state)
        assertFalse(apk.isVerified)
        assertEquals(ResourceVerificationStatus.UNVERIFIED.name, apk.verificationStatus)
        assertTrue(apk.capabilitiesCsv.contains("ANDROID_APK_BUILD"))
        assertTrue(apk.platformScope == "HOST_ONLY")
    }

    // ---------- 7. PAT masking & secret protection ----------

    @Test
    fun patFieldIsMaskedAndTokensAreRedacted() {
        val screenSource = File("src/main/java/com/gyama/app/ui/screens/SystemScreens.kt").readText()
        assertTrue(
            "PAT input must use PasswordVisualTransformation",
            screenSource.contains("PasswordVisualTransformation")
        )
        assertTrue(
            "PAT input must support explicit reveal/hide",
            screenSource.contains("VisualTransformation.None") &&
                screenSource.contains("VisibilityOff")
        )
        assertFalse(
            "PAT value must never be written to Log",
            Regex("Log\\.[a-z]\\([^)]*patInput").containsMatchIn(screenSource)
        )

        val keyManager = ApiKeyManager(memoryStore())
        assertEquals("••••wxyz", ApiKeyManager.maskSecret("github_pat_123456wxyz"))
        val redacted = ApiKeyManager.redactSecrets(
            "request failed for github_pat_1234567890abcdef and gsk_abcdefghijklmnop"
        )
        assertFalse(redacted.contains("github_pat_1234567890abcdef"))
        assertFalse(redacted.contains("gsk_abcdefghijklmnop"))
        assertTrue(redacted.contains("[REDACTED]"))

        val saved = keyManager.saveKey(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID, "ghp_1234567890abcdef")
        assertTrue(saved.isSuccess)
        // Transport access is internal, and only a masked hint is returned to callers.
        assertFalse(saved.getOrThrow().contains("1234567890abcdef"))
    }

    // ---------- 8. Zero-cost enforcement ----------

    @Test
    fun noPaidResourceIsSeededAndPaidTierIsAlwaysBlocked() {
        val entries = FreeResourceCatalog.builtInEntries(now = 1000L)
        assertTrue(entries.isNotEmpty())
        assertTrue(
            "No built-in resource may be a paid tier",
            entries.none { it.tierPolicy == ResourceTierPolicy.PAID.name }
        )
        assertTrue(
            "No built-in resource may opt into billing",
            entries.none { it.freeTierConditions.contains("billing enabled", ignoreCase = true) }
        )
        assertEquals(GeneralResourceGroup.HARDWARE_LOCAL, GeneralResourceGroup.of("HARDWARE_LOCAL"))
        assertEquals(
            GeneralResourceGroup.BUILD_EXECUTION,
            GeneralResourceGroup.of(ResourceRegisterCategory.COMPUTE_CI.name)
        )
        assertEquals(
            GeneralResourceGroup.CLOUD_STORAGE,
            GeneralResourceGroup.of(ResourceRegisterCategory.DATABASE_STORAGE.name)
        )
        assertEquals(
            GeneralResourceGroup.APIS_SERVICES,
            GeneralResourceGroup.of(ResourceRegisterCategory.AUTH_DOMAINS_SECRETS.name)
        )
    }

    @Test
    fun quotaExhaustedResourceIsNotRetriedBeforeReset() = runTest {
        val db = inMemoryDb()
        val now = 40_000_000L
        try {
            db.resourceRegisterDao().upsert(
                resource(
                    id = "quota_limited_service",
                    state = GeneralResourceState.QUOTA_EXHAUSTED,
                    quotaLimit = 50,
                    quotaRemaining = 0,
                    quotaResetAt = now + 3_600_000,
                    platformScope = "REMOTE_SERVICE"
                )
            )
            val report = GeneralResourceHealthService.refresh(
                dao = db.resourceRegisterDao(),
                environment = environment(now),
                apiKeyManager = null,
                now = now
            )
            val after = report.resources.first { it.id == "quota_limited_service" }
            assertEquals(GeneralResourceState.QUOTA_EXHAUSTED.name, after.state)
            assertEquals(0L, after.quotaRemaining)
            assertEquals(now, after.lastHealthCheckAt)
        } finally {
            db.close()
        }
    }

    // ---------- 9. Batch 1 AI provider regression ----------

    @Test
    fun batch1AiProviderSeedingAndUnverifiedRemoteCatalogBehaviourRemainIntact() = runTest {
        val db = inMemoryDb()
        val keyManager = ApiKeyManager(memoryStore())
        try {
            AiProviderRepository(db, keyManager).seedBuiltInCatalogIfNeeded()
            val providers = db.aiProviderDao().getAllProvidersSnapshot()
            assertTrue("Built-in AI providers must still seed", providers.isNotEmpty())

            val statuses = FreeResourceCatalog.refreshCatalogStatuses(
                dao = db.resourceRegisterDao(),
                apiKeyManager = keyManager,
                probeRemoteReachability = false
            ).associateBy { it.id }
            assertEquals("CONFIG_REQUIRED", statuses["ci_github_actions"]?.status)
            assertEquals("VERIFIED_FREE", statuses["db_android_room"]?.status)
            assertEquals("VERIFIED_FREE", statuses["dist_local_zip_apk"]?.status)
            assertEquals(
                "AI provider rows must be untouched by the resource catalog",
                providers.size,
                db.aiProviderDao().getAllProvidersSnapshot().size
            )
        } finally {
            db.close()
        }
    }

    // ------------------------------------------------------------------
    // Frozen v5 schema (mirrors MIGRATION_1_2..MIGRATION_4_5 output).
    // ------------------------------------------------------------------

    private fun createV5Schema(db: SQLiteDatabase) {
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
                `lastCheckedAt` INTEGER,
                `lastSuccessfulInferenceAt` INTEGER,
                `lastErrorCategory` TEXT NOT NULL DEFAULT '',
                `retryEligible` INTEGER NOT NULL DEFAULT 1,
                `successCount` INTEGER NOT NULL DEFAULT 0,
                `failureCount` INTEGER NOT NULL DEFAULT 0,
                `avgLatencyMs` INTEGER,
                `lastLatencyMs` INTEGER,
                `isChatCapable` INTEGER NOT NULL DEFAULT 1,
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
            """
            CREATE TABLE IF NOT EXISTS `founder_approvals` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `projectId` INTEGER NOT NULL,
                `runId` TEXT NOT NULL,
                `stageName` TEXT NOT NULL,
                `gateTitle` TEXT NOT NULL,
                `summary` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `founderNote` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL,
                `decidedAt` INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_founder_approvals_projectId` ON `founder_approvals` (`projectId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_founder_approvals_runId` ON `founder_approvals` (`runId`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `resource_registers` (
                `id` TEXT NOT NULL,
                `category` TEXT NOT NULL,
                `providerName` TEXT NOT NULL,
                `serviceType` TEXT NOT NULL,
                `tierPolicy` TEXT NOT NULL,
                `status` TEXT NOT NULL,
                `endpointUrl` TEXT NOT NULL,
                `freeLimitSummary` TEXT NOT NULL,
                `lastCheckedAt` INTEGER,
                PRIMARY KEY(`id`)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_resource_registers_category` ON `resource_registers` (`category`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `project_memories` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `projectId` INTEGER NOT NULL,
                `versionTag` TEXT NOT NULL,
                `summary` TEXT NOT NULL,
                `architectureDecisions` TEXT NOT NULL,
                `deliveredArtifactsJson` TEXT NOT NULL,
                `maintenanceStatus` TEXT NOT NULL,
                `lastHealthCheckAt` INTEGER,
                `createdAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_project_memories_projectId` ON `project_memories` (`projectId`)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `self_audit_reports` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `scope` TEXT NOT NULL,
                `totalRunsAnalyzed` INTEGER NOT NULL,
                `completionRatePercent` INTEGER NOT NULL,
                `avgFixAttempts` REAL NOT NULL,
                `verifiedFixRatePercent` INTEGER NOT NULL,
                `topFailureCategories` TEXT NOT NULL,
                `recommendations` TEXT NOT NULL,
                `createdAt` INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }
}
