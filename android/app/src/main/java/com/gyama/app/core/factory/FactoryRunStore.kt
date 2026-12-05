package com.gyama.app.core.factory

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Atomic disk-backed persistence store for autonomous 17-stage Factory runs.
 * Preserves Room v4 database schema untouched while providing full checkpoint recovery
 * across app restarts or process kills.
 */
class FactoryRunStore(
    private val runsDir: File
) {
    private val mutex = Mutex()
    private val _runsFlow = MutableStateFlow<Map<Long, FactoryProjectRun>>(loadAllFromDisk())
    val runsFlow: StateFlow<Map<Long, FactoryProjectRun>> = _runsFlow.asStateFlow()

    init {
        recoverInterruptedRunsSync()
    }

    private fun loadAllFromDisk(): Map<Long, FactoryProjectRun> {
        if (!runsDir.exists()) return emptyMap()
        val loaded = linkedMapOf<Long, FactoryProjectRun>()
        runsDir.listFiles { f -> f.isFile && f.name.endsWith(".json") && !f.name.endsWith(".tmp.json") }
            ?.forEach { file ->
                val text = runCatching { file.readText(StandardCharsets.UTF_8) }.getOrNull() ?: return@forEach
                val run = FactoryJsonCodec.decodeRun(text) ?: return@forEach
                loaded[run.projectId] = run
            }
        return loaded
    }

    /**
     * Any run left in RUNNING or QUEUED after an unexpected process termination is
     * marked INTERRUPTED cleanly so Founder Dashboard & Project UI offer exact stage-level resume.
     */
    private fun recoverInterruptedRunsSync() {
        val current = _runsFlow.value
        if (current.isEmpty()) return
        var changed = false
        val updated = current.toMutableMap()
        val now = System.currentTimeMillis()
        for ((projectId, run) in current) {
            if (run.status == FactoryRunStatus.RUNNING || run.status == FactoryRunStatus.QUEUED) {
                val fixedStages = run.stages.map { st ->
                    if (st.status == StageStatus.RUNNING) {
                        st.copy(
                            status = StageStatus.PENDING,
                            errorDetail = "Interrupted before stage completed; ready to resume from checkpoint."
                        )
                    } else st
                }
                val recovered = run.copy(
                    status = FactoryRunStatus.INTERRUPTED,
                    stages = fixedStages,
                    updatedAtMillis = now,
                    lastErrorSummary = "Process interrupted during ${run.stages.getOrNull(run.currentStageIndex)?.stage?.name ?: "execution"}. Resume available."
                )
                updated[projectId] = recovered
                writeAtomic(recovered)
                changed = true
            }
        }
        if (changed) {
            _runsFlow.value = updated
        }
    }

    fun getRunSnapshot(projectId: Long): FactoryProjectRun? = _runsFlow.value[projectId]

    suspend fun saveRun(run: FactoryProjectRun) {
        mutex.withLock {
            writeAtomic(run)
            val next = _runsFlow.value.toMutableMap()
            next[run.projectId] = run
            _runsFlow.value = next
        }
    }

    suspend fun deleteRun(projectId: Long) {
        mutex.withLock {
            val file = fileForProject(projectId)
            if (file.exists()) file.delete()
            val next = _runsFlow.value.toMutableMap()
            next.remove(projectId)
            _runsFlow.value = next
        }
    }

    private fun fileForProject(projectId: Long): File {
        if (!runsDir.exists()) runsDir.mkdirs()
        return File(runsDir, "project_$projectId.json")
    }

    private fun writeAtomic(run: FactoryProjectRun) {
        if (!runsDir.exists()) runsDir.mkdirs()
        val target = fileForProject(run.projectId)
        val tmp = File(runsDir, "project_${run.projectId}.tmp.json")
        tmp.writeText(FactoryJsonCodec.encodeRun(run), StandardCharsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeText(tmp.readText(StandardCharsets.UTF_8), StandardCharsets.UTF_8)
            tmp.delete()
        }
    }

    companion object {
        fun computeDashboardSummary(runs: Collection<FactoryProjectRun>): FactoryDashboardSummary {
            val latestByProject = runs.toList()
            val allAgents = latestByProject.flatMap { it.agentExecutions }
            return FactoryDashboardSummary(
                totalRuns = latestByProject.size,
                activeRuns = latestByProject.count { it.status == FactoryRunStatus.RUNNING || it.status == FactoryRunStatus.QUEUED },
                completedRuns = latestByProject.count { it.status == FactoryRunStatus.COMPLETED },
                failedRuns = latestByProject.count { it.status == FactoryRunStatus.FAILED },
                pausedQuotaRuns = latestByProject.count { it.status == FactoryRunStatus.PAUSED_QUOTA },
                interruptedRuns = latestByProject.count { it.status == FactoryRunStatus.INTERRUPTED },
                toolchainBlockedRuns = latestByProject.count { it.status == FactoryRunStatus.BUILD_BLOCKED_TOOLCHAIN },
                passedBuilds = latestByProject.count { it.buildReport?.passed == true },
                failedBuilds = latestByProject.count { it.buildReport != null && !it.buildReport.passed },
                passedTestSuites = latestByProject.count { it.testReport?.passed == true },
                totalRecoveryAttempts = latestByProject.sumOf { it.recoveryHistory.size },
                verifiedFixesCount = latestByProject.sumOf { run -> run.recoveryHistory.count { it.outcome == "VERIFIED_FIX" } },
                totalExecutionTimeMs = latestByProject.sumOf { it.totalDurationMs },
                activeAgentCount = allAgents.count { it.status == AgentExecutionStatus.RUNNING },
                completedAgentTasks = allAgents.sumOf { it.completedTasks },
                zipDeliverablesCount = latestByProject.count { it.zipFileName.isNotBlank() && it.zipDeliverablePath.isNotBlank() }
            )
        }
    }
}
