package com.gyama.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.core.security.EncryptedSecretKeyStore
import com.gyama.app.core.security.SecurePrefs
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.repository.AiProviderRepository

/**
 * Controlled background WorkManager worker to refresh provider model catalogs
 * only when due (respecting 6-hour interval caching and rate limits) without resetting usage counters.
 */
class CatalogRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val db = GyamaDatabase.getInstance(applicationContext)
            val securePrefs = SecurePrefs(applicationContext)
            if (!securePrefs.isEncryptionAvailable) {
                return Result.success()
            }
            val keyManager = ApiKeyManager(EncryptedSecretKeyStore(securePrefs))
            val repo = AiProviderRepository(db, keyManager)
            repo.reconcileAllProviderHealthStates()
            val providers = db.aiProviderDao().getAllProvidersSnapshot()
            for (provider in providers) {
                if (provider.isEnabled && !provider.isManuallyPaused && provider.supportsModelDiscovery) {
                    val keys = db.aiApiKeyDao().getKeysForProvider(provider.id)
                    if (keys.any { it.isEnabled && keyManager.hasKey(it.id) }) {
                        repo.refreshCatalogIfDue(provider.id, force = false)
                    }
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
