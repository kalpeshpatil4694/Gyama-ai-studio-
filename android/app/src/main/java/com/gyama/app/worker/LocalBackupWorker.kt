package com.gyama.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.gyama.app.core.export.BackupExporter
import com.gyama.app.data.local.GyamaDatabase
import com.gyama.app.data.repository.GyamaRepository

/**
 * Optional local-only WorkManager task to write a JSON snapshot of Room records
 * into app-private storage. Never transmits data over the network.
 */
class LocalBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val db = GyamaDatabase.getInstance(applicationContext)
            val repo = GyamaRepository(db, BackupExporter(applicationContext))
            repo.exportFullBackup()
            Result.success()
        } catch (_: Exception) {
            Result.failure()
        }
    }
}
