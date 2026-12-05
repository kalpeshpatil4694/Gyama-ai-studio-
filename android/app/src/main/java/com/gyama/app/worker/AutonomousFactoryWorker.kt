package com.gyama.app.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.gyama.app.GyamaApplication
import com.gyama.app.core.factory.FactoryRunStatus
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.data.repository.ProductFactoryRepository
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

interface FactoryWorkScheduler {
    fun enqueueFactoryRun(
        projectId: Long,
        targetPlatform: TargetRuntimePlatform,
        resume: Boolean,
        initialDelayMillis: Long = 0L,
        requireFounderApproval: Boolean = true
    )

    fun cancelFactoryRun(projectId: Long)
}

class WorkManagerFactoryWorkScheduler(
    private val context: Context
) : FactoryWorkScheduler {

    internal fun buildWorkRequest(
        projectId: Long,
        targetPlatform: TargetRuntimePlatform,
        resume: Boolean,
        initialDelayMillis: Long = 0L,
        requireFounderApproval: Boolean = true
    ): androidx.work.OneTimeWorkRequest {
        val input = Data.Builder()
            .putLong(AutonomousFactoryWorker.KEY_PROJECT_ID, projectId)
            .putString(AutonomousFactoryWorker.KEY_TARGET_PLATFORM, targetPlatform.name)
            .putBoolean(AutonomousFactoryWorker.KEY_RESUME, resume)
            .putBoolean(AutonomousFactoryWorker.KEY_REQUIRE_FOUNDER_APPROVAL, requireFounderApproval)
            .build()

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val builder = OneTimeWorkRequestBuilder<AutonomousFactoryWorker>()
            .setInputData(input)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .addTag(TAG_FACTORY_WORK)
            .addTag(projectTag(projectId))

        if (initialDelayMillis > 0L) {
            builder.setInitialDelay(initialDelayMillis, TimeUnit.MILLISECONDS)
        }
        return builder.build()
    }

    override fun enqueueFactoryRun(
        projectId: Long,
        targetPlatform: TargetRuntimePlatform,
        resume: Boolean,
        initialDelayMillis: Long,
        requireFounderApproval: Boolean
    ) {
        val request = buildWorkRequest(
            projectId = projectId,
            targetPlatform = targetPlatform,
            resume = resume,
            initialDelayMillis = initialDelayMillis,
            requireFounderApproval = requireFounderApproval
        )
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            uniqueWorkName(projectId),
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    override fun cancelFactoryRun(projectId: Long) {
        WorkManager.getInstance(context.applicationContext)
            .cancelUniqueWork(uniqueWorkName(projectId))
    }

    companion object {
        const val TAG_FACTORY_WORK = "gyama_autonomous_factory"
        fun uniqueWorkName(projectId: Long): String = "gyama_factory_run_$projectId"
        fun projectTag(projectId: Long): String = "gyama_factory_project_$projectId"
    }
}

/**
 * Resumable WorkManager worker for executing GYAMA's 17-stage autonomous factory pipeline
 * reliably in the background across Activity recreation, process death, network loss, and quota resets.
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

        val resumeRequested = inputData.getBoolean(KEY_RESUME, true) || runAttemptCount > 0
        val requireFounderApproval = inputData.getBoolean(KEY_REQUIRE_FOUNDER_APPROVAL, true)
        val app = applicationContext as? GyamaApplication ?: return Result.failure()
        return executeFactoryWork(
            repository = app.productFactoryRepository,
            projectId = projectId,
            platform = platform,
            resumeRequested = resumeRequested,
            requireFounderApproval = requireFounderApproval,
            workScheduler = WorkManagerFactoryWorkScheduler(applicationContext)
        )
    }

    companion object {
        const val KEY_PROJECT_ID = "factory_project_id"
        const val KEY_TARGET_PLATFORM = "factory_target_platform"
        const val KEY_RESUME = "factory_resume"
        const val KEY_REQUIRE_FOUNDER_APPROVAL = "factory_require_founder_approval"

        suspend fun executeFactoryWork(
            repository: ProductFactoryRepository,
            projectId: Long,
            platform: TargetRuntimePlatform,
            resumeRequested: Boolean,
            requireFounderApproval: Boolean = true,
            workScheduler: FactoryWorkScheduler? = null,
            nowMillisProvider: () -> Long = { System.currentTimeMillis() }
        ): Result {
            val existing = repository.getRunSnapshot(projectId)
            if (existing?.status == FactoryRunStatus.CANCELLED) {
                return Result.failure()
            }
            if (existing?.status == FactoryRunStatus.COMPLETED && resumeRequested && existing.targetPlatform == platform) {
                return Result.success()
            }
            val isResumableStatus = existing != null && (
                existing.status == FactoryRunStatus.QUEUED ||
                    existing.status == FactoryRunStatus.PAUSED_QUOTA ||
                    existing.status == FactoryRunStatus.INTERRUPTED ||
                    existing.status == FactoryRunStatus.AWAITING_FOUNDER_APPROVAL
                )
            val effectiveRequireApproval = if (isResumableStatus && existing.targetPlatform == platform && resumeRequested) {
                existing.requireFounderApproval
            } else {
                requireFounderApproval
            }

            // Never resume a quota-paused run before its recorded quota reset time.
            val now = nowMillisProvider()
            val quotaPausedRun = existing != null &&
                existing.targetPlatform == platform &&
                resumeRequested && (
                    existing.status == FactoryRunStatus.PAUSED_QUOTA ||
                        (existing.status == FactoryRunStatus.QUEUED &&
                            existing.stages.any { it.status == com.gyama.app.core.factory.StageStatus.PAUSED_QUOTA })
                    )
            val existingResetAt = existing?.resumeQuotaResetAtMillis
            if (quotaPausedRun && existingResetAt != null && existingResetAt > now) {
                val remainingDelayMs = (existingResetAt - now).coerceAtLeast(1_000L)
                return if (workScheduler != null) {
                    workScheduler.enqueueFactoryRun(
                        projectId = projectId,
                        targetPlatform = platform,
                        resume = true,
                        initialDelayMillis = remainingDelayMs,
                        requireFounderApproval = effectiveRequireApproval
                    )
                    Result.success()
                } else {
                    Result.retry()
                }
            }

            return try {
                val run = repository.startOrResumeRun(
                    projectId = projectId,
                    targetPlatform = platform,
                    resumeIfPausedOrInterrupted = resumeRequested,
                    requireFounderApproval = effectiveRequireApproval
                )
                when (run.status) {
                    FactoryRunStatus.COMPLETED,
                    FactoryRunStatus.BUILD_BLOCKED_TOOLCHAIN,
                    FactoryRunStatus.AWAITING_FOUNDER_APPROVAL -> Result.success()
                    FactoryRunStatus.PAUSED_QUOTA -> {
                        val afterNow = nowMillisProvider()
                        val targetResetAt = run.resumeQuotaResetAtMillis
                        if (workScheduler != null && targetResetAt != null && targetResetAt > afterNow) {
                            workScheduler.enqueueFactoryRun(
                                projectId = projectId,
                                targetPlatform = platform,
                                resume = true,
                                initialDelayMillis = (targetResetAt - afterNow).coerceAtLeast(1_000L),
                                requireFounderApproval = effectiveRequireApproval
                            )
                            Result.success()
                        } else {
                            Result.retry()
                        }
                    }
                    FactoryRunStatus.INTERRUPTED,
                    FactoryRunStatus.QUEUED -> Result.retry()
                    else -> Result.failure()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                Result.retry()
            }
        }
    }
}
