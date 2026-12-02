package com.gyama.app

import android.app.Application
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.core.future.OfflineExpansionRegistry
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.EncryptedSecretKeyStore
import com.gyama.app.core.security.SecurePrefs
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.repository.AiProviderRepository
import com.gyama.app.data.repository.GyamaRepository
import com.gyama.app.data.repository.SettingsRepository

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
    val expansionRegistry: OfflineExpansionRegistry = OfflineExpansionRegistry()

    override fun onCreate() {
        super.onCreate()
        database = GyamaDatabase.getInstance(this)
        repository = GyamaRepository(database, BackupExporter(this))
        settingsRepository = SettingsRepository(this)
        securePrefs = SecurePrefs(this)
        apiKeyManager = ApiKeyManager(EncryptedSecretKeyStore(securePrefs))
        aiProviderRepository = AiProviderRepository(database, apiKeyManager)
    }
}
