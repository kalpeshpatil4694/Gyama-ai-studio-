package com.gyama.app.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.gyama.app.GyamaApplication
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.TargetRuntimePlatform

/**
 * Resumable WorkManager worker for executing GYAMA's 17-stage autonomous factory pipeline
 * reliably in the background and supporting quota-reset resumption.
 */
class AutonomousFactoryWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val projectId = inputData.getLong(KEY_PROJECT_ID, -1L)
        if (projectId <= 0L) return Result.failure()

        val platformName = inputData.getString(KEY_TARGET_PLATFORM)
        val platform = runCatching {
            if (platformName != null) TargetRuntimePlatform.valueOf(platformName)
            else TargetRuntimePlatform.PORTABLE_WEB_APP
        }.getOrDefault(TargetRuntimePlatform.PORTABLE_WEB_APP)

        return try {
            val app = applicationContext as? GyamaApplication ?: return Result.failure()
            val run = app.productFactoryRepository.startOrResumeRun(
                projectId = projectId,
                targetPlatform = platform,
                resumeIfPausedOrInterrupted = true
            )
            when (run.status) {
                FactoryRunStatus.COMPLETED -> Result.success()
                FactoryRunStatus.PAUSED_QUOTA, FactoryRunStatus.INTERRUPTED -> Result.retry()
                else -> Result.failure()
            }
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        const val KEY_PROJECT_ID = "factory_project_id"
        const val KEY_TARGET_PLATFORM = "factory_target_platform"
    }
}
