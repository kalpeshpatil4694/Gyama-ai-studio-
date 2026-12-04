package com.gyama.app.core.factory

import com.gyama.app.core.ai.AiRequest
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.AiTaskType
import java.io.File

/**
 * Targeted Bug-Fixing Engine used during Stage 13 (AUTOMATIC_BUG_FIXING).
 *
 * Guarantees:
 * - Reads exact failing file diagnostics and test errors from disk.
 * - Filters out previously failed fix strategies recorded in [recoveryHistory] and
 *   [knownFailuresSummary] so GYAMA does not loop blindly on the same failed fix.
 * - Uses the live AI router (zero unauthorized paid spend) first to produce a targeted patch,
 *   and validates/writes patched file safely into the sandboxed workspace.
 * - Never marks a fix as verified here — only Stage 14 (RETESTING) promotes a fix to VERIFIED_FIX.
 */
class FactoryCodeRepairEngine(
    private val workspaceManager: FactoryWorkspaceManager
) {
    data class RepairAttemptOutcome(
        val modifiedFiles: List<String>,
        val appliedFixSummary: String,
        val tokensUsed: Long = 0L,
        val quotaPausedResetMillis: Long? = null,
        val abortedError: String? = null
    )

    suspend fun attemptTargetedFix(
        projectDir: File,
        projectName: String,
        requirements: String,
        diagnostics: List<BuildDiagnostic>,
        failedTests: List<TestCaseResult>,
        previousRecoveryAttempts: List<RecoveryAttemptRecord>,
        knownAvoidanceNotes: List<String>,
        executeAi: suspend (AiRequest) -> AiRoutingOutcome
    ): RepairAttemptOutcome {
        val targetFiles = (diagnostics.map { it.filePath } + inferFilesFromFailedTests(failedTests))
            .distinct()
            .filter { it.isNotBlank() && File(projectDir, it).exists() }
            .ifEmpty { listOf("app.js", "index.html", "storage.js") }

        val previouslyFailedFixes = previousRecoveryAttempts
            .filter { it.outcome == "FAILED" }
            .map { "${it.errorCategory}: ${it.appliedFixSummary}" }

        val fileSnippets = targetFiles.mapNotNull { path ->
            val content = workspaceManager.readWorkspaceFile(projectDir, path).getOrNull() ?: return@mapNotNull null
            "FILE: $path\n```\n$content\n```"
        }.joinToString("\n\n")

        val diagSummary = diagnostics.joinToString("\n") {
            "- [${it.category}] ${it.filePath}:${it.lineNumber} -> ${it.message}"
        }.ifBlank { "No syntax diagnostics; functional test failure(s) below." }

        val testSummary = failedTests.joinToString("\n") {
            "- [${it.testId}] ${it.name}: ${it.detail}"
        }

        val avoidanceBlock = (previouslyFailedFixes + knownAvoidanceNotes)
            .distinct()
            .joinToString("\n") { "- DO NOT REPEAT FAILED APPROACH: $it" }

        val prompt = """
            You are GYAMA's Autonomous Bug-Fixing Engineer.
            Fix ONLY the failing files listed below for project "$projectName".
            Requirements summary:
            ${requirements.take(1200)}

            Build Diagnostics:
            $diagSummary

            Failed Automated Tests:
            $testSummary

            ${if (avoidanceBlock.isNotBlank()) "Avoid Failed Approaches:\n$avoidanceBlock\n" else ""}

            Current Failing Files:
            $fileSnippets

            Return ONLY complete repaired files using exact markers:
            ===FILE: <relative_path>===
            <full repaired file contents>
            ===END_FILE===
        """.trimIndent()

        val aiOutcome = executeAi(
            AiRequest(
                prompt = prompt,
                taskType = AiTaskType.PROJECT_PLANNING,
                allowBillableExecution = false,
                maxTokens = 2048
            )
        )

        return when (aiOutcome) {
            is AiRoutingOutcome.Success -> {
                val extracted = extractMarkedFiles(aiOutcome.response.text)
                val written = mutableListOf<String>()
                for ((relPath, newContent) in extracted) {
                    if (newContent.isNotBlank()) {
                        val res = workspaceManager.writeWorkspaceFile(projectDir, relPath, newContent)
                        if (res.isSuccess) {
                            written += relPath
                        }
                    }
                }
                val fixSummary = if (written.isNotEmpty()) {
                    "AI-repaired ${written.joinToString(", ")} via ${aiOutcome.response.providerName}/${aiOutcome.response.modelId}"
                } else {
                    "AI response did not contain valid ===FILE: ...=== blocks; no files updated."
                }
                RepairAttemptOutcome(
                    modifiedFiles = written,
                    appliedFixSummary = fixSummary,
                    tokensUsed = (aiOutcome.response.totalTokens ?: 0).toLong(),
                    abortedError = if (written.isEmpty()) fixSummary else null
                )
            }
            is AiRoutingOutcome.Failure -> {
                RepairAttemptOutcome(
                    modifiedFiles = emptyList(),
                    appliedFixSummary = "Repair skipped: ${aiOutcome.detailMessage}",
                    quotaPausedResetMillis = aiOutcome.earliestResetAtMillis,
                    abortedError = aiOutcome.detailMessage
                )
            }
        }
    }

    private fun inferFilesFromFailedTests(failedTests: List<TestCaseResult>): List<String> {
        val files = mutableListOf<String>()
        for (t in failedTests) {
            val d = "${t.testId} ${t.detail}".lowercase()
            if ("index.html" in d || "html" in d || "dom" in d) files += "index.html"
            if ("styles.css" in d || "css" in d) files += "styles.css"
            if ("storage.js" in d || "localstorage" in d || "persistence" in d) files += "storage.js"
            if ("app.js" in d || "validation" in d || "crud" in d) files += "app.js"
            if ("run_tests.html" in d || "tests.json" in d) {
                files += "tests/tests.json"
                files += "tests/run_tests.html"
            }
        }
        return files.distinct()
    }

    companion object {
        private val FILE_BLOCK_REGEX = Regex(
            """===FILE:\s*([^\n=]+?)\s*===\s*\n([\s\S]*?)\n===END_FILE===""",
            setOf(RegexOption.MULTILINE)
        )

        fun extractMarkedFiles(text: String): Map<String, String> {
            val out = linkedMapOf<String, String>()
            FILE_BLOCK_REGEX.findAll(text).forEach { match ->
                val rawPath = match.groupValues[1].trim()
                val body = stripMarkdownCodeFences(match.groupValues[2])
                if (rawPath.isNotBlank() && body.isNotBlank()) {
                    out[rawPath] = body
                }
            }
            return out
        }

        private fun stripMarkdownCodeFences(body: String): String {
            val trimmed = body.trim()
            if (!trimmed.startsWith("```")) return trimmed
            val firstNewline = trimmed.indexOf('\n')
            if (firstNewline == -1) return trimmed
            val withoutOpen = trimmed.substring(firstNewline + 1)
            return if (withoutOpen.trimEnd().endsWith("```")) {
                withoutOpen.trimEnd().removeSuffix("```").trimEnd()
            } else {
                withoutOpen
            }
        }
    }
}
