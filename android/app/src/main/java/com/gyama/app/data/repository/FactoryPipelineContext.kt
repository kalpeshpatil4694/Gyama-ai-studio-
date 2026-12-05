package com.gyama.app.data.repository

import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.data.local.entity.ProjectEntity
import java.io.File

/**
 * Shared mutable execution context for a single mutex-guarded
 * autonomous factory pipeline invocation.
 */
internal data class FactoryRunExecutionContext(
    val projectId: Long,
    val project: ProjectEntity,
    val workspaceDir: File,
    val canResume: Boolean,
    var run: FactoryProjectRun,
    val executionLogs: MutableList<String> = mutableListOf(),
    var requirementsSummary: String = "",
    val featureKeywords: List<String> = emptyList(),
    val projectContextStr: String = "",
    val isCrudDomain: Boolean = false,
    var architectureSummary: String = "",
    var knownGoodPatterns: List<String> = emptyList(),
    var knownFailureAvoidance: List<String> = emptyList(),
    var generatedFilesInMemory: Map<String, String> = emptyMap(),
    var generatedBinaryFilesInMemory: Map<String, ByteArray> = emptyMap(),
    var resolvedAndroidApplicationId: String = ""
) {
    val targetPlatform: TargetRuntimePlatform
        get() = run.targetPlatform

    val plannedFilePaths: List<String>
        get() = run.targetPlatform.plannedFilePaths
}

internal sealed interface StageStepOutcome {
    data class Advance(val nextStageIndex: Int) : StageStepOutcome
    data class Terminate(val run: FactoryProjectRun) : StageStepOutcome
}
