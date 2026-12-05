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
        targetPlatform: TargetRuntimePlatform = TargetRuntimePlatform.PORTABLE_WEB_APP,
        executeAi: suspend (AiRequest) -> AiRoutingOutcome
    ): RepairAttemptOutcome {
        val workspacePaths = workspaceManager.listWorkspaceFiles(projectDir).map { it.relativePath }
        val canonicalKtDir = AndroidProjectScaffolder.computeApplicationId(projectName).replace('.', '/')
        val actualMainKt = workspacePaths.firstOrNull { it.endsWith("MainActivity.kt", true) && !it.contains("/test/", true) }
            ?: "app/src/main/java/$canonicalKtDir/MainActivity.kt"
        val actualLogicKt = workspacePaths.firstOrNull { it.endsWith(".kt", true) && !it.contains("/test/", true) && it.substringAfterLast('/').contains("logic", true) }
            ?: "app/src/main/java/$canonicalKtDir/AppLogic.kt"
        val actualStorageKt = workspacePaths.firstOrNull { it.endsWith(".kt", true) && !it.contains("/test/", true) && it.substringAfterLast('/').contains("storage", true) }
            ?: "app/src/main/java/$canonicalKtDir/AppStorage.kt"
        val actualTestKt = workspacePaths.firstOrNull { it.endsWith(".kt", true) && (it.contains("/test/", true) || it.endsWith("Test.kt", true)) }
            ?: "app/src/test/java/$canonicalKtDir/AppLogicTest.kt"

        val diagTargets = diagnostics
            .filter { isFileAllowedForPlatform(it.filePath, targetPlatform) }
            .groupBy { it.filePath }
            .entries
            .sortedByDescending { it.value.size }
            .map { it.key }
        val testTargets = inferFilesFromFailedTests(projectDir, failedTests, targetPlatform)
            .filter { isFileAllowedForPlatform(it, targetPlatform) }
        val defaultCandidates = when (targetPlatform) {
            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> listOf(
                actualLogicKt,
                actualMainKt,
                actualStorageKt,
                "app/src/main/AndroidManifest.xml",
                actualTestKt,
                "app/build.gradle.kts"
            )
            TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> listOf(
                "app_logic.py",
                "main.py",
                "storage.py",
                "tests/test_app.py",
                "requirements.txt"
            )
            TargetRuntimePlatform.PORTABLE_WEB_APP,
            TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION -> listOf(
                "app.js",
                "index.html",
                "storage.js",
                "tests/run_tests.html",
                "tests/tests.json"
            )
        }
        val orderedCandidates = (diagTargets + testTargets + defaultCandidates)
            .map { it.trim() }
            .filter { it.isNotBlank() && isFileAllowedForPlatform(it, targetPlatform) }
            .distinct()

        val previouslyFailedFiles = previousRecoveryAttempts
            .filter { it.outcome == "FAILED" }
            .mapNotNull { rec ->
                orderedCandidates.firstOrNull { cand -> rec.rootCause.contains(cand) || rec.appliedFixSummary.contains(cand) }
            }
            .toSet()
        val primaryFile = orderedCandidates.firstOrNull { it !in previouslyFailedFiles }
            ?: orderedCandidates.firstOrNull()
            ?: when (targetPlatform) {
                TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> actualLogicKt
                TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> "app_logic.py"
                else -> "app.js"
            }
        val primaryContent = workspaceManager.readWorkspaceFile(projectDir, primaryFile).getOrNull()

        val previouslyFailedFixes = previousRecoveryAttempts
            .filter { it.outcome == "FAILED" }
            .map { "${it.errorCategory}: ${it.appliedFixSummary}" }

        val fileContextBlock = if (primaryContent != null) {
            "Current content of failing file `$primaryFile`:\n```\n${primaryContent.take(14000)}\n```"
        } else {
            "Target file `$primaryFile` is currently MISSING from workspace and must be created cleanly."
        }

        // Provide compact cross-file contracts so app.js / tests stay 100% consistent without inflating token count
        val crossFileContracts = buildCrossFileContracts(projectDir, primaryFile)

        val diagSummary = diagnostics
            .filter { it.filePath == primaryFile || orderedCandidates.size <= 1 }
            .ifEmpty { diagnostics.filter { isFileAllowedForPlatform(it.filePath, targetPlatform) } }
            .joinToString("\n") {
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
            Fix ONLY `$primaryFile` for project "$projectName".
            Requirements summary:
            ${requirements.take(1000)}

            Build Diagnostics:
            $diagSummary

            Failed Automated Tests:
            $testSummary

            ${if (crossFileContracts.isNotBlank()) "Cross-File Contracts (MUST match exactly):\n$crossFileContracts\n" else ""}
            ${if (avoidanceBlock.isNotBlank()) "Avoid Failed Approaches:\n$avoidanceBlock\n" else ""}

            $fileContextBlock

            Return ONLY the complete repaired `$primaryFile` using exact markers (no extra prose):
            ===FILE: $primaryFile===
            <full repaired file contents>
            ===END_FILE===
        """.trimIndent()

        val firstOutcome = executeAi(
            AiRequest(
                prompt = prompt,
                taskType = AiTaskType.PROJECT_PLANNING,
                allowBillableExecution = false,
                maxTokens = 4000
            )
        )

        val resolvedSuccess: AiRoutingOutcome.Success = when (firstOutcome) {
            is AiRoutingOutcome.Failure -> {
                return RepairAttemptOutcome(
                    modifiedFiles = emptyList(),
                    appliedFixSummary = "Repair skipped: ${firstOutcome.detailMessage}",
                    quotaPausedResetMillis = firstOutcome.earliestResetAtMillis,
                    abortedError = firstOutcome.detailMessage
                )
            }
            is AiRoutingOutcome.Success -> {
                val firstExtracted = extractMarkedFiles(
                    text = firstOutcome.response.text,
                    expectedFiles = listOf(primaryFile)
                )
                if (firstExtracted.isNotEmpty()) {
                    firstOutcome
                } else {
                    // Format-correction retry with sibling model failover when first response omitted markers/fences
                    val retryPrompt = """
                        Return ONLY the complete repaired `$primaryFile` file with ZERO explanation or markdown commentary outside the markers.
                        Required format:
                        ===FILE: $primaryFile===
                        <complete corrected file content>
                        ===END_FILE===
                    """.trimIndent() + "\n\n" + fileContextBlock + "\n\nErrors to fix:\n$diagSummary\n$testSummary"
                    var retryOutcome = executeAi(
                        AiRequest(
                            prompt = retryPrompt,
                            taskType = AiTaskType.PROJECT_PLANNING,
                            allowBillableExecution = false,
                            maxTokens = 4000,
                            excludedModelIds = setOf(firstOutcome.response.modelId)
                        )
                    )
                    if (retryOutcome is AiRoutingOutcome.Failure && retryOutcome.errorKey == "ai_no_ready_provider") {
                        retryOutcome = executeAi(
                            AiRequest(
                                prompt = retryPrompt,
                                taskType = AiTaskType.PROJECT_PLANNING,
                                allowBillableExecution = false,
                                maxTokens = 4000
                            )
                        )
                    }
                    when (retryOutcome) {
                        is AiRoutingOutcome.Success -> retryOutcome
                        is AiRoutingOutcome.Failure -> {
                            return RepairAttemptOutcome(
                                modifiedFiles = emptyList(),
                                appliedFixSummary = "Repair retry skipped: ${retryOutcome.detailMessage}",
                                quotaPausedResetMillis = retryOutcome.earliestResetAtMillis,
                                abortedError = retryOutcome.detailMessage
                            )
                        }
                    }
                }
            }
        }

        val extracted = extractMarkedFiles(
            text = resolvedSuccess.response.text,
            expectedFiles = listOf(primaryFile)
        )
        val written = mutableListOf<String>()
        for ((relPath, newContent) in extracted) {
            if (!isFileAllowedForPlatform(relPath, targetPlatform)) continue
            val existingSize = workspaceManager.readWorkspaceFile(projectDir, relPath).getOrNull()?.trim()?.length ?: 0
            val trimmedNew = newContent.trim()
            val isDestructiveStub = trimmedNew.length < 40 ||
                (existingSize >= 300 && trimmedNew.length < 60 && !trimmedNew.contains("fun ") && !trimmedNew.contains("function "))
            if (newContent.isNotBlank() && !isDestructiveStub) {
                val res = workspaceManager.writeWorkspaceFile(projectDir, relPath, newContent)
                if (res.isSuccess) {
                    written += relPath
                }
            }
        }
        val fixSummary = if (written.isNotEmpty()) {
            "AI-repaired ${written.joinToString(", ")} via ${resolvedSuccess.response.providerName}/${resolvedSuccess.response.modelId}"
        } else {
            "AI response did not produce a valid repair for $primaryFile; no files updated."
        }
        val totalTok = ((firstOutcome as? AiRoutingOutcome.Success)?.response?.totalTokens ?: 0).toLong() +
            (if (resolvedSuccess !== firstOutcome) (resolvedSuccess.response.totalTokens ?: 0).toLong() else 0L)
        return RepairAttemptOutcome(
            modifiedFiles = written,
            appliedFixSummary = fixSummary,
            tokensUsed = totalTok,
            abortedError = if (written.isEmpty()) fixSummary else null
        )
    }

    private fun isFileAllowedForPlatform(relativePath: String, targetPlatform: TargetRuntimePlatform): Boolean {
        val lower = relativePath.trim().lowercase()
        return when (targetPlatform) {
            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN ->
                lower.endsWith(".kt") || lower.endsWith(".kts") || lower.endsWith(".xml") ||
                    lower.endsWith(".properties") || lower.endsWith(".pro")
            TargetRuntimePlatform.PYTHON_CLI_DESKTOP ->
                lower.endsWith(".py") || lower.endsWith(".json") || lower == "requirements.txt" || lower.endsWith(".md")
            TargetRuntimePlatform.PORTABLE_WEB_APP,
            TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION ->
                lower.endsWith(".html") || lower.endsWith(".css") || lower.endsWith(".js") ||
                    lower.endsWith(".json") || lower.endsWith(".md")
        }
    }

    private fun buildCrossFileContracts(projectDir: File, targetFile: String): String {
        val parts = mutableListOf<String>()
        if (targetFile != "index.html") {
            val html = workspaceManager.readWorkspaceFile(projectDir, "index.html").getOrNull().orEmpty()
            if (html.isNotBlank()) {
                val ids = Regex("""\bid\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
                    .findAll(html)
                    .map { it.groupValues[1] }
                    .distinct()
                    .toList()
                if (ids.isNotEmpty()) {
                    parts += "- Exact DOM IDs in index.html: ${ids.joinToString(", ")}"
                }
            }
        }
        if (targetFile != "storage.js") {
            val storage = workspaceManager.readWorkspaceFile(projectDir, "storage.js").getOrNull().orEmpty()
            if (storage.isNotBlank()) {
                val fns = Regex("""\bfunction\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*\(([^)]*)\)""")
                    .findAll(storage)
                    .map { "${it.groupValues[1]}(${it.groupValues[2].trim()})" }
                    .distinct()
                    .toList()
                if (fns.isNotEmpty()) {
                    parts += "- Functions defined in storage.js: ${fns.joinToString(", ")}"
                }
            }
        }
        if (targetFile == "tests/run_tests.html") {
            val appJs = workspaceManager.readWorkspaceFile(projectDir, "app.js").getOrNull().orEmpty()
            if (appJs.isNotBlank()) {
                val appFns = Regex("""\bfunction\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*\(([^)]*)\)""")
                    .findAll(appJs)
                    .map { "${it.groupValues[1]}(${it.groupValues[2].trim()})" }
                    .distinct()
                    .take(12)
                    .toList()
                if (appFns.isNotEmpty()) {
                    parts += "- Functions defined in app.js: ${appFns.joinToString(", ")}"
                }
            }
        }
        if (targetFile.endsWith(".kt", ignoreCase = true) || targetFile.endsWith(".kts", ignoreCase = true)) {
            val ktFiles = workspaceManager.listWorkspaceFiles(projectDir)
                .filter { it.relativePath.endsWith(".kt", ignoreCase = true) && it.relativePath != targetFile }
                .associate { it.relativePath to workspaceManager.readWorkspaceFile(projectDir, it.relativePath).getOrDefault("") }
            val ktApi = AndroidProjectScaffolder.extractKotlinPublicApiSummary(ktFiles)
            if (ktApi.isNotBlank()) {
                parts += ktApi
            }
        }
        return parts.joinToString("\n")
    }

    private fun inferFilesFromFailedTests(
        projectDir: File,
        failedTests: List<TestCaseResult>,
        targetPlatform: TargetRuntimePlatform = TargetRuntimePlatform.PORTABLE_WEB_APP
    ): List<String> {
        val workspacePaths = workspaceManager.listWorkspaceFiles(projectDir).map { it.relativePath }
        val ktTestPath = workspacePaths.firstOrNull { it.endsWith(".kt", true) && (it.contains("/test/", true) || it.endsWith("Test.kt", true)) }
            ?: "app/src/test/java/com/generated/app/AppLogicTest.kt"
        val ktLogicPath = workspacePaths.firstOrNull { it.endsWith(".kt", true) && !it.contains("/test/", true) && it.substringAfterLast('/').contains("logic", true) }
            ?: "app/src/main/java/com/generated/app/AppLogic.kt"
        val ktMainPath = workspacePaths.firstOrNull { it.endsWith("MainActivity.kt", true) && !it.contains("/test/", true) }
            ?: "app/src/main/java/com/generated/app/MainActivity.kt"
        val ktStoragePath = workspacePaths.firstOrNull { it.endsWith(".kt", true) && !it.contains("/test/", true) && it.substringAfterLast('/').contains("storage", true) }
            ?: "app/src/main/java/com/generated/app/AppStorage.kt"
        val files = mutableListOf<String>()
        for (t in failedTests) {
            val d = "${t.testId} ${t.detail}".lowercase()
            when (targetPlatform) {
                TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> {
                    if ("applogictest.kt" in d || "t8_" in d) files += ktTestPath
                    if ("applogic.kt" in d || "validation" in d || "t4_" in d || "t6_" in d || "t7_" in d) {
                        files += ktLogicPath
                    }
                    if ("mainactivity.kt" in d || "compose" in d || "t3_" in d) files += ktMainPath
                    if ("appstorage.kt" in d || "persistence" in d || "t5_" in d) files += ktStoragePath
                    if ("androidmanifest" in d) files += "app/src/main/AndroidManifest.xml"
                }
                TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> {
                    if ("test_app.py" in d || "t8_" in d) files += "tests/test_app.py"
                    if ("app_logic.py" in d || "validation" in d || "t4_" in d || "t6_" in d || "t7_" in d) files += "app_logic.py"
                    if ("main.py" in d || "t3_" in d) files += "main.py"
                    if ("storage.py" in d || "persistence" in d || "t5_" in d) files += "storage.py"
                }
                TargetRuntimePlatform.PORTABLE_WEB_APP,
                TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION -> {
                    if ("tests/run_tests.html" in d || "run_tests.html" in d || "test runner" in d) files += "tests/run_tests.html"
                    if ("tests/tests.json" in d || "tests.json" in d) files += "tests/tests.json"
                    if ("t8_test_runner_suite" in d) {
                        files += "tests/run_tests.html"
                        files += "tests/tests.json"
                    }
                    if ("app.js" in d || "validation" in d || "crud" in d || "t4_" in d || "t6_" in d || "t7_" in d) files += "app.js"
                    if ("index.html" in d || "html" in d || "dom" in d || "t3_" in d) files += "index.html"
                    if ("styles.css" in d || "css" in d) files += "styles.css"
                    if ("storage.js" in d || "localstorage" in d || "persistence" in d || "t5_" in d) files += "storage.js"
                }
            }
        }
        return files.distinct()
    }

    companion object {
        private val KNOWN_PROJECT_FILES = listOf(
            "tests/run_tests.html",
            "tests/tests.json",
            "index.html",
            "styles.css",
            "storage.js",
            "app.js",
            "app/src/main/java/com/generated/app/MainActivity.kt",
            "app/src/main/java/com/generated/app/AppStorage.kt",
            "app/src/main/java/com/generated/app/AppLogic.kt",
            "app/src/test/java/com/generated/app/AppLogicTest.kt",
            "app/src/main/AndroidManifest.xml",
            "app/build.gradle.kts",
            "tests/test_app.py",
            "app_logic.py",
            "storage.py",
            "main.py",
            "requirements.txt"
        )

        private val FILE_HEADER_REGEX = Regex("""^===FILE:\s*([^\n=]+?)\s*===\s*$""")
        private val END_FILE_REGEX = Regex("""^===END_FILE===\s*$""")

        /**
         * Extracts generated files from AI responses with high resilience:
         * 1. Parses standard `===FILE: path=== ... ===END_FILE===` markers (tolerating CRLF and
         *    missing final `===END_FILE===` before next `===FILE:` or EOF).
         * 2. Falls back to markdown headings/labels (`### app.js`, `FILE: app.js`, `` `index.html` ``)
         *    followed by fenced code blocks (```` ``` ````) if `===FILE:` markers were omitted.
         * 3. If [expectedFiles] has a single file and the response contains one fenced code block,
         *    maps that code block cleanly to the single requested file.
         */
        fun extractMarkedFiles(
            text: String,
            expectedFiles: List<String> = emptyList()
        ): Map<String, String> {
            val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
            val out = linkedMapOf<String, String>()
            val lines = normalized.lines()

            // Pass 1: Structured ===FILE: ...=== line scanner
            var currentPath: String? = null
            val currentBuffer = StringBuilder()
            fun flushCurrent() {
                val p = currentPath?.trim().orEmpty()
                if (p.isNotBlank()) {
                    val cleaned = stripMarkdownCodeFences(currentBuffer.toString())
                    if (cleaned.isNotBlank()) {
                        out[p] = cleaned
                    }
                }
                currentPath = null
                currentBuffer.setLength(0)
            }

            for (line in lines) {
                val trimmed = line.trim()
                val headerMatch = FILE_HEADER_REGEX.matchEntire(trimmed)
                if (headerMatch != null) {
                    flushCurrent()
                    currentPath = headerMatch.groupValues[1].trim()
                    continue
                }
                if (END_FILE_REGEX.matches(trimmed)) {
                    flushCurrent()
                    continue
                }
                if (currentPath != null) {
                    if (currentBuffer.isNotEmpty()) currentBuffer.append('\n')
                    currentBuffer.append(line)
                }
            }
            flushCurrent()
            if (out.isNotEmpty()) return out

            // Pass 2: Markdown heading/label + fenced code block fallback
            val candidatePaths = (expectedFiles + KNOWN_PROJECT_FILES)
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct()
                .sortedByDescending { it.length }

            val fencedBlocks = mutableListOf<Pair<String?, String>>()
            var pendingLabel: String? = null
            var inFence = false
            var fenceLang = ""
            val fenceBuf = StringBuilder()

            for (line in lines) {
                val trimmed = line.trim()
                if (!inFence) {
                    if (trimmed.startsWith("```")) {
                        inFence = true
                        fenceLang = trimmed.removePrefix("```").trim().lowercase()
                        fenceBuf.setLength(0)
                    } else if (trimmed.isNotEmpty()) {
                        val mentioned = candidatePaths.firstOrNull { cand ->
                            val idx = trimmed.lowercase().indexOf(cand.lowercase())
                            idx >= 0
                        }
                        if (mentioned != null) {
                            pendingLabel = mentioned
                        }
                    }
                } else {
                    if (trimmed == "```") {
                        inFence = false
                        val body = fenceBuf.toString().trim()
                        if (body.isNotBlank()) {
                            val resolvedLabel = pendingLabel ?: inferSingleTargetFromFence(fenceLang, expectedFiles)
                            fencedBlocks += (resolvedLabel to body)
                        }
                        pendingLabel = null
                    } else {
                        if (fenceBuf.isNotEmpty()) fenceBuf.append('\n')
                        fenceBuf.append(line)
                    }
                }
            }
            // Handle truncated trailing fence if output stopped just before closing ```
            if (inFence && fenceBuf.isNotBlank()) {
                val resolvedLabel = pendingLabel ?: inferSingleTargetFromFence(fenceLang, expectedFiles)
                if (resolvedLabel != null) {
                    fencedBlocks += (resolvedLabel to fenceBuf.toString().trim())
                }
            }

            for ((label, body) in fencedBlocks) {
                if (!label.isNullOrBlank()) {
                    val prev = out[label]
                    if (prev == null || body.length >= prev.length) {
                        out[label] = body
                    }
                }
            }
            if (out.isNotEmpty()) return out

            // Pass 3: Single expected file with raw code response (no markers/fences)
            val single = expectedFiles.singleOrNull()
            if (single != null && looksLikeCodeForTarget(normalized, single)) {
                out[single] = stripMarkdownCodeFences(normalized)
            }
            return out
        }

        private fun inferSingleTargetFromFence(fenceLang: String, expectedFiles: List<String>): String? {
            if (expectedFiles.size == 1) return expectedFiles.first()
            return when (fenceLang.lowercase()) {
                "html", "htm" ->
                    expectedFiles.firstOrNull { it == "index.html" }
                        ?: expectedFiles.firstOrNull { it.endsWith(".html", ignoreCase = true) }
                "css" ->
                    expectedFiles.firstOrNull { it == "styles.css" }
                        ?: expectedFiles.firstOrNull { it.endsWith(".css", ignoreCase = true) }
                "js", "javascript" ->
                    expectedFiles.firstOrNull { it == "app.js" }
                        ?: expectedFiles.firstOrNull { it.endsWith(".js", ignoreCase = true) }
                "json" ->
                    expectedFiles.firstOrNull { it.endsWith(".json", ignoreCase = true) }
                "kotlin", "kt" ->
                    expectedFiles.firstOrNull { it.endsWith(".kt", ignoreCase = true) }
                "kts", "gradle" ->
                    expectedFiles.firstOrNull { it.endsWith(".kts", ignoreCase = true) }
                "xml" ->
                    expectedFiles.firstOrNull { it.endsWith(".xml", ignoreCase = true) }
                "python", "py" ->
                    expectedFiles.firstOrNull { it.endsWith(".py", ignoreCase = true) }
                else -> null
            }
        }

        private fun looksLikeCodeForTarget(text: String, target: String): Boolean {
            val t = text.trim()
            if (t.length < 24) return false
            return when {
                target.endsWith(".html") -> t.contains("<html", true) || t.contains("<!doctype", true)
                target.endsWith(".json") -> t.startsWith("{") && t.endsWith("}")
                target.endsWith(".css") -> t.contains("{") && t.contains("}") && !t.startsWith("{")
                target.endsWith(".js") -> t.contains("function ") || t.contains("const ") || t.contains("let ") || t.contains("localStorage") || t.contains("document.")
                target.endsWith(".kt") || target.endsWith(".kts") -> t.contains("package ") || t.contains("fun ") || t.contains("class ") || t.contains("plugins {") || t.contains("android {")
                target.endsWith(".xml") -> t.contains("<manifest") || t.contains("<application") || t.contains("<?xml")
                target.endsWith(".py") -> t.contains("def ") || t.contains("import ") || t.contains("class ")
                target.endsWith("requirements.txt") -> t.isNotBlank() && !t.contains("```")
                else -> false
            }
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
                withoutOpen.trimEnd()
            }
        }
    }
}
