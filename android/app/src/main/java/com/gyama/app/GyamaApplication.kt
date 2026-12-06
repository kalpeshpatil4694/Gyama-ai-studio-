package com.gyama.app

import android.app.Application
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.gyama.app.core.device.GeneralResourceEnvironmentProbe
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.factory.FactoryRunStore
import com.gyama.app.core.factory.FactoryWorkspaceManager
import com.gyama.app.core.future.OfflineExpansionRegistry
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.EncryptedSecretKeyStore
import com.gyama.app.core.security.SecurePrefs
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.repository.AiProviderRepository
import com.gyama.app.data.repository.GyamaRepository
import com.gyama.app.data.repository.ProductFactoryRepository
import com.gyama.app.data.repository.SettingsRepository
import com.gyama.app.worker.CatalogRefreshWorker
import com.gyama.app.worker.FactoryWorkScheduler
import com.gyama.app.worker.WorkManagerFactoryWorkScheduler
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Lightweight manual dependency container.
 * Keeps build fast, free, and easily maintainable without heavy DI frameworks.
 */
class GyamaApplication : Application() {
    lateinit var database: GyamaDatabase
        private set
    lateinit var repository: GyamaRepository
        private set
    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var securePrefs: SecurePrefs
        private set
    lateinit var apiKeyManager: ApiKeyManager
        private set
    lateinit var aiProviderRepository: AiProviderRepository
        private set
    lateinit var productFactoryRepository: ProductFactoryRepository
        private set
    lateinit var factoryWorkScheduler: FactoryWorkScheduler
        private set

    /** Batch 2B: measured hardware/tool/delivery-capability probe. */
    lateinit var environmentProbe: GeneralResourceEnvironmentProbe
        private set
    val expansionRegistry: OfflineExpansionRegistry = OfflineExpansionRegistry()

    override fun onCreate() {
        super.onCreate()
        database = GyamaDatabase.getInstance(this)
        val exporter = BackupExporter(this)
        repository = GyamaRepository(database, exporter)
        settingsRepository = SettingsRepository(this)
        securePrefs = SecurePrefs(this)
        apiKeyManager = ApiKeyManager(EncryptedSecretKeyStore(securePrefs))
        aiProviderRepository = AiProviderRepository(database, apiKeyManager)
        val workspaceManager = FactoryWorkspaceManager(File(filesDir, "factory_workspaces"))
        val runStore = FactoryRunStore(File(filesDir, "factory_runs"))
        productFactoryRepository = ProductFactoryRepository(
            database = database,
            aiProviderRepository = aiProviderRepository,
            exporter = exporter,
            workspaceManager = workspaceManager,
            runStore = runStore,
            assetLoader = { rel -> runCatching { assets.open(rel).use { it.readBytes() } }.getOrNull() }
        )
        factoryWorkScheduler = WorkManagerFactoryWorkScheduler(this)
        environmentProbe = GeneralResourceEnvironmentProbe(this)
        scheduleControlledCatalogRefresh()
    }

    private fun scheduleControlledCatalogRefresh() {
        runCatching {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val work = PeriodicWorkRequestBuilder<CatalogRefreshWorker>(12, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(this).enqueueUniquePeriodicWork(
                "gyama_catalog_refresh",
                ExistingPeriodicWorkPolicy.KEEP,
                work
            )
        }
    }
}
