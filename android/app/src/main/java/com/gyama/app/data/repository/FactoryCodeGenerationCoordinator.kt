package com.gyama.app.data.repository

import com.gyama.app.core.ai.AiRequest
import com.gyama.app.core.ai.AiRoutingOutcome
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.factory.AgentExecutionStatus
import com.gyama.app.core.factory.AndroidProjectScaffolder
import com.gyama.app.core.factory.FactoryAgentRole
import com.gyama.app.core.factory.FactoryCodeRepairEngine
import com.gyama.app.core.factory.FactoryDeliveryStageStatus
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.FactoryStage
import com.gyama.app.core.factory.FactoryWorkspaceManager
import com.gyama.app.core.factory.StageStatus
import com.gyama.app.core.factory.TargetRuntimePlatform

/**
 * Executes Stage 8 (SOURCE_CODE_GENERATION) across isolated specialist teams
 * (Frontend, Database, Backend/Logic, QA) and preserves strict Android/Python/Web isolation.
 */
internal class FactoryCodeGenerationCoordinator(
    private val aiProviderRepository: AiProviderRepository,
    private val workspaceManager: FactoryWorkspaceManager,
    private val stateCoordinator: FactoryRunStateCoordinator,
    private val assetLoader: ((String) -> ByteArray?)?
) {
    private class CodeGenSession(
        val ctx: FactoryRunExecutionContext,
        val stage: FactoryStage = FactoryStage.SOURCE_CODE_GENERATION,
        val accumulatedFiles: LinkedHashMap<String, String> = linkedMapOf(),
        var lastProviderLabel: String = "",
        val reqContext: String = ctx.project.requirements.ifBlank { ctx.requirementsSummary }.take(1200),
        val featureHint: String = if (ctx.featureKeywords.isNotEmpty()) {
            "Include domain capabilities/terms: ${ctx.featureKeywords.joinToString(", ")}."
        } else ""
    )

    suspend fun executeSourceCodeGeneration(
        ctx: FactoryRunExecutionContext,
        stageIdx: Int
    ): StageStepOutcome {
        val stage = FactoryStage.SOURCE_CODE_GENERATION
        stateCoordinator.markStage(
            ctx,
            stage,
            StageStatus.RUNNING,
            FactoryAgentRole.BACKEND_AGENT,
            inputSummary = "Dispatching modular generation across Specialist Agent Teams"
        )
        val session = CodeGenSession(ctx = ctx)
        for (path in ctx.plannedFilePaths) {
            if (!isAllowedPathForPlatform(path, ctx.targetPlatform)) continue
            val existingOnDisk = workspaceManager.readWorkspaceFile(ctx.workspaceDir, path).getOrNull()
            if (!existingOnDisk.isNullOrBlank()) {
                session.accumulatedFiles[path] = existingOnDisk
            }
        }

        val generationFailure: FactoryProjectRun? = if (!ctx.targetPlatform.isWebBased) {
            when (ctx.targetPlatform) {
                TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> generateAndroidNativeSources(session)
                TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> generatePythonSources(session)
                else -> null
            }
        } else {
            generateWebSources(session)
        }
        if (generationFailure != null) {
            return StageStepOutcome.Terminate(generationFailure)
        }

        if (session.accumulatedFiles.isEmpty()) {
            return StageStepOutcome.Terminate(
                stateCoordinator.failRunAndHoldProject(
                    ctx,
                    stage,
                    FactoryAgentRole.BACKEND_AGENT,
                    "AI did not return structured ===FILE: ...=== artifacts."
                )
            )
        }

        ctx.generatedFilesInMemory = session.accumulatedFiles.toMap()
        markFrontendTeamCompleted(ctx)
        stateCoordinator.markStage(
            ctx = ctx,
            stage = stage,
            status = StageStatus.COMPLETED,
            agent = FactoryAgentRole.BACKEND_AGENT,
            outputSummary = "Generated ${session.accumulatedFiles.size} source/test file(s) via Specialist Teams (${session.lastProviderLabel.ifBlank { "verified cache" }}).",
            artifactPaths = session.accumulatedFiles.keys.toList()
        )
        return StageStepOutcome.Advance(stageIdx + 1)
    }

    private suspend fun markFrontendTeamCompleted(ctx: FactoryRunExecutionContext) {
        val feTs = System.currentTimeMillis()
        stateCoordinator.updateRun(ctx) { current ->
            current.copy(
                agentExecutions = current.agentExecutions.map { ag ->
                    if (ag.role == FactoryAgentRole.FRONTEND_AGENT) {
                        val doneCount = ag.completedTasks + 1
                        ag.copy(
                            status = AgentExecutionStatus.COMPLETED,
                            assignedTasks = maxOf(ag.assignedTasks, doneCount),
                            completedTasks = doneCount,
                            lastSummary = "Frontend Team completed UI & CSS modules.",
                            updatedAtMillis = feTs
                        )
                    } else ag
                }
            )
        }
    }

    private suspend fun generateAndroidNativeSources(session: CodeGenSession): FactoryProjectRun? {
        val ctx = session.ctx
        val ktPkg = ctx.resolvedAndroidApplicationId
        val ktPkgDir = ktPkg.replace('.', '/')
        val mainKtRel = "app/src/main/java/$ktPkgDir/MainActivity.kt"
        val storageKtRel = "app/src/main/java/$ktPkgDir/AppStorage.kt"
        val logicKtRel = "app/src/main/java/$ktPkgDir/AppLogic.kt"
        val testKtRel = "app/src/test/java/$ktPkgDir/AppLogicTest.kt"

        generateAndroidFrontendTeam(session, ktPkg, mainKtRel)?.let { return it }
        generateAndroidDatabaseTeam(session, ktPkg, storageKtRel)?.let { return it }
        generateAndroidBackendTeam(session, ktPkg, logicKtRel)?.let { return it }
        generateAndroidQaTeam(session, ktPkg, testKtRel)?.let { return it }

        val scaffold = AndroidProjectScaffolder.ensureCompleteAndroidProject(
            project = ctx.project,
            runId = ctx.run.runId,
            existingTextFiles = session.accumulatedFiles,
            assetLoader = assetLoader
        )
        session.accumulatedFiles.clear()
        session.accumulatedFiles.putAll(scaffold.textFiles)
        ctx.generatedBinaryFilesInMemory = scaffold.binaryFiles
        ctx.resolvedAndroidApplicationId = scaffold.applicationId
        persistAndCheckpoint(session, session.accumulatedFiles)
        for ((binPath, binBytes) in ctx.generatedBinaryFilesInMemory) {
            workspaceManager.writeWorkspaceBytes(ctx.workspaceDir, binPath, binBytes)
        }
        stateCoordinator.updateRun(ctx) {
            it.copy(
                deliveryStatus = FactoryDeliveryStageStatus.SOURCE_GENERATED,
                artifacts = workspaceManager.listWorkspaceFiles(ctx.workspaceDir)
            )
        }
        return null
    }

    private suspend fun generateAndroidFrontendTeam(
        session: CodeGenSession,
        ktPkg: String,
        mainKtRel: String
    ): FactoryProjectRun? {
        val ctx = session.ctx
        val hasMainKt = session.accumulatedFiles.keys.any {
            it.endsWith("MainActivity.kt", ignoreCase = true) || it.endsWith("Activity.kt", ignoreCase = true)
        }
        if (hasMainKt) return null
        val ktFePrompt = """
            You are GYAMA's Frontend Specialist Team (Android Jetpack Compose UI).
            Generate a pure Android Kotlin app (DO NOT generate HTML, CSS, or JavaScript) for:
            Project: ${ctx.project.name}
            Description: ${ctx.project.description}
            Requirements: ${session.reqContext}
            ${session.featureHint}
            Architecture hints: ${ctx.architectureSummary.take(900)}

            Output ONLY using EXACT markers:
            ===FILE: $mainKtRel===
            <complete ComponentActivity + Jetpack Compose UI using package $ktPkg>
            ===END_FILE===
            ===FILE: app/build.gradle.kts===
            <valid Android Gradle script for $ktPkg>
            ===END_FILE===
        """.trimIndent()
        val feRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.FRONTEND_AGENT,
            prompt = ktFePrompt,
            expectedFiles = listOf(mainKtRel, "app/build.gradle.kts"),
            maxTokens = 2600
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = feRes.first
        if (feRes.second.isEmpty()) {
            return stateCoordinator.failRunAndHoldProject(
                ctx,
                session.stage,
                FactoryAgentRole.FRONTEND_AGENT,
                "Frontend Team did not return structured Kotlin Compose MainActivity.kt artifacts."
            )
        }
        persistAndCheckpoint(session, feRes.second)
        return null
    }

    private suspend fun generateAndroidDatabaseTeam(
        session: CodeGenSession,
        ktPkg: String,
        storageKtRel: String
    ): FactoryProjectRun? {
        val ctx = session.ctx
        val hasStorageKt = session.accumulatedFiles.keys.any {
            it.endsWith(".kt", ignoreCase = true) && it.substringAfterLast('/').contains("storage", ignoreCase = true)
        }
        if (hasStorageKt) return null
        val ktDbPrompt = """
            You are GYAMA's Database & Persistence Specialist Team.
            Generate ONLY `$storageKtRel` for "${ctx.project.name}" (${session.reqContext}).
            Rules: package $ktPkg; use SharedPreferences/File/org.json inside try { ... } catch (e: Exception) { ... }. Zero web files.
            ===FILE: $storageKtRel===
            <complete AppStorage.kt>
            ===END_FILE===
        """.trimIndent()
        val dbRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.DATABASE_AGENT,
            prompt = ktDbPrompt,
            expectedFiles = listOf(storageKtRel),
            maxTokens = 1400
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = dbRes.first
        if (dbRes.second.keys.none { it.endsWith(".kt", ignoreCase = true) }) {
            return stateCoordinator.failRunAndHoldProject(
                ctx,
                session.stage,
                FactoryAgentRole.DATABASE_AGENT,
                "Database Team did not return valid AppStorage.kt module."
            )
        }
        persistAndCheckpoint(session, dbRes.second)
        return null
    }

    private suspend fun generateAndroidBackendTeam(
        session: CodeGenSession,
        ktPkg: String,
        logicKtRel: String
    ): FactoryProjectRun? {
        val ctx = session.ctx
        val hasLogicKt = session.accumulatedFiles.keys.any {
            it.endsWith(".kt", ignoreCase = true) &&
                !it.contains("/test/", ignoreCase = true) &&
                it.substringAfterLast('/').contains("logic", ignoreCase = true)
        }
        val hasManifest = session.accumulatedFiles.keys.any { it.endsWith("AndroidManifest.xml", ignoreCase = true) }
        if (hasLogicKt && hasManifest) return null
        val domainGuidance = if (ctx.isCrudDomain) {
            "Implement add/create, edit/update, toggle/complete, delete/remove Kotlin functions and .isBlank()/.trim() input validation."
        } else {
            "Implement accurate Kotlin domain functions, .trim()/toDoubleOrNull() input validation, and clear error states."
        }
        val ktBePrompt = """
            You are GYAMA's Backend & Domain Logic Specialist Team.
            Generate pure Kotlin `AppLogic.kt` and `AndroidManifest.xml` (NO HTML/JS/CSS) for "${ctx.project.name}" (${session.reqContext}).
            ${session.featureHint}
            $domainGuidance
            Output ONLY using EXACT markers:
            ===FILE: $logicKtRel===
            <complete package $ktPkg AppLogic.kt>
            ===END_FILE===
            ===FILE: app/src/main/AndroidManifest.xml===
            <valid AndroidManifest.xml declaring MainActivity>
            ===END_FILE===
        """.trimIndent()
        val beRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.BACKEND_AGENT,
            prompt = ktBePrompt,
            expectedFiles = listOf(logicKtRel, "app/src/main/AndroidManifest.xml"),
            maxTokens = 2600
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = beRes.first
        if (beRes.second.keys.none { it.endsWith(".kt", ignoreCase = true) }) {
            return stateCoordinator.failRunAndHoldProject(
                ctx,
                session.stage,
                FactoryAgentRole.BACKEND_AGENT,
                "Backend Team did not return valid AppLogic.kt module."
            )
        }
        persistAndCheckpoint(session, beRes.second)
        return null
    }

    private suspend fun generateAndroidQaTeam(
        session: CodeGenSession,
        ktPkg: String,
        testKtRel: String
    ): FactoryProjectRun? {
        val ctx = session.ctx
        val hasTestKt = session.accumulatedFiles.keys.any {
            it.endsWith(".kt", ignoreCase = true) &&
                (it.contains("/test/", ignoreCase = true) || it.substringAfterLast('/').endsWith("Test.kt", ignoreCase = true))
        }
        if (hasTestKt) return null
        val ktApiContract = AndroidProjectScaffolder.extractKotlinPublicApiSummary(session.accumulatedFiles)
        val ktQaPrompt = """
            You are GYAMA's QA & Test Engineering Team.
            Generate JUnit 4 unit tests in `$testKtRel` (package $ktPkg) for "${ctx.project.name}" (${session.reqContext}).
            ${if (ktApiContract.isNotBlank()) "MUST call ONLY real public types/functions actually declared in production Kotlin files below:\n$ktApiContract\n" else ""}
            ===FILE: $testKtRel===
            <complete @Test JUnit class calling real production functions above>
            ===END_FILE===
        """.trimIndent()
        val qaRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.QA_AGENT,
            prompt = ktQaPrompt,
            expectedFiles = listOf(testKtRel),
            maxTokens = 1600
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = qaRes.first
        if (qaRes.second.isNotEmpty()) persistAndCheckpoint(session, qaRes.second)
        return null
    }

    private suspend fun generatePythonSources(session: CodeGenSession): FactoryProjectRun? {
        generatePythonFrontendTeam(session)?.let { return it }
        generatePythonDatabaseTeam(session)?.let { return it }
        generatePythonBackendTeam(session)?.let { return it }
        generatePythonQaTeam(session)?.let { return it }
        return null
    }

    private suspend fun generatePythonFrontendTeam(session: CodeGenSession): FactoryProjectRun? {
        val ctx = session.ctx
        if ("main.py" in session.accumulatedFiles && "requirements.txt" in session.accumulatedFiles) return null
        val pyFePrompt = """
            You are GYAMA's Frontend Specialist Team (Python CLI / Desktop UI).
            Generate a pure Python application (DO NOT generate HTML, CSS, or JavaScript) for:
            Project: ${ctx.project.name}
            Description: ${ctx.project.description}
            Requirements: ${session.reqContext}
            ${session.featureHint}
            Output ONLY using EXACT markers:
            ===FILE: main.py===
            <complete main.py importing storage & app_logic with def main() and if __name__ == '__main__':>
            ===END_FILE===
            ===FILE: requirements.txt===
            # Pure Python standard library (zero required paid deps)
            ===END_FILE===
        """.trimIndent()
        val feRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.FRONTEND_AGENT,
            prompt = pyFePrompt,
            expectedFiles = listOf("main.py", "requirements.txt"),
            maxTokens = 2000
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = feRes.first
        if ("main.py" !in feRes.second) {
            return stateCoordinator.failRunAndHoldProject(
                ctx,
                session.stage,
                FactoryAgentRole.FRONTEND_AGENT,
                "Frontend Team did not return structured main.py Python module."
            )
        }
        persistAndCheckpoint(session, feRes.second)
        return null
    }

    private suspend fun generatePythonDatabaseTeam(session: CodeGenSession): FactoryProjectRun? {
        val ctx = session.ctx
        if ("storage.py" in session.accumulatedFiles) return null
        val pyDbPrompt = """
            You are GYAMA's Database & Persistence Specialist Team.
            Generate ONLY `storage.py` for "${ctx.project.name}" (${session.reqContext}) using Python json module inside try:/except. Zero web files.
            ===FILE: storage.py===
            <complete storage.py>
            ===END_FILE===
        """.trimIndent()
        val dbRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.DATABASE_AGENT,
            prompt = pyDbPrompt,
            expectedFiles = listOf("storage.py"),
            maxTokens = 1024
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = dbRes.first
        if ("storage.py" !in dbRes.second) {
            return stateCoordinator.failRunAndHoldProject(
                ctx,
                session.stage,
                FactoryAgentRole.DATABASE_AGENT,
                "Database Team did not return valid storage.py module."
            )
        }
        persistAndCheckpoint(session, dbRes.second)
        return null
    }

    private suspend fun generatePythonBackendTeam(session: CodeGenSession): FactoryProjectRun? {
        val ctx = session.ctx
        if ("app_logic.py" in session.accumulatedFiles) return null
        val pyBePrompt = """
            You are GYAMA's Backend & Domain Logic Specialist Team.
            Generate ONLY `app_logic.py` (NO HTML/JS/CSS) for "${ctx.project.name}" (${session.reqContext}).
            ${session.featureHint}
            Include input validation (.strip()/ValueError), clean domain functions, and zero eval()/exec().
            ===FILE: app_logic.py===
            <complete app_logic.py>
            ===END_FILE===
        """.trimIndent()
        val beRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.BACKEND_AGENT,
            prompt = pyBePrompt,
            expectedFiles = listOf("app_logic.py"),
            maxTokens = 2200
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = beRes.first
        if ("app_logic.py" !in beRes.second) {
            return stateCoordinator.failRunAndHoldProject(
                ctx,
                session.stage,
                FactoryAgentRole.BACKEND_AGENT,
                "Backend Team did not return valid app_logic.py module."
            )
        }
        persistAndCheckpoint(session, beRes.second)
        return null
    }

    private suspend fun generatePythonQaTeam(session: CodeGenSession): FactoryProjectRun? {
        val ctx = session.ctx
        if ("tests/test_app.py" in session.accumulatedFiles) return null
        val pyQaPrompt = """
            You are GYAMA's QA & Test Engineering Team.
            Generate Python `unittest` tests in `tests/test_app.py` for "${ctx.project.name}" (${session.reqContext}).
            ===FILE: tests/test_app.py===
            <complete unittest.TestCase suite>
            ===END_FILE===
        """.trimIndent()
        val qaRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.QA_AGENT,
            prompt = pyQaPrompt,
            expectedFiles = listOf("tests/test_app.py"),
            maxTokens = 1200
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = qaRes.first
        if (qaRes.second.isNotEmpty()) persistAndCheckpoint(session, qaRes.second)
        return null
    }

    private suspend fun generateWebSources(session: CodeGenSession): FactoryProjectRun? {
        generateWebFrontendTeam(session)?.let { return it }
        generateWebDatabaseTeam(session)?.let { return it }
        generateWebBackendTeam(session)?.let { return it }
        generateWebQaTeam(session)?.let { return it }
        return null
    }

    private suspend fun generateWebFrontendTeam(session: CodeGenSession): FactoryProjectRun? {
        val ctx = session.ctx
        if ("index.html" in session.accumulatedFiles && "styles.css" in session.accumulatedFiles) return null
        val frontendPrompt = """
            You are GYAMA's Frontend Specialist Team (UI & CSS Engineering).
            Generate clean, accessible, mobile-responsive HTML5 & CSS for:
            Project: ${ctx.project.name}
            Description: ${ctx.project.description}
            Requirements: ${session.reqContext}
            ${session.featureHint}
            Architecture hints: ${ctx.architectureSummary.take(900)}

            Rules:
            1. Output ONLY `index.html` and `styles.css` using EXACT markers:
               ===FILE: index.html===
               <complete HTML5 linking styles.css, storage.js, app.js and interactive inputs/buttons + visible #errorBanner>
               ===END_FILE===
               ===FILE: styles.css===
               <complete responsive dark-mode CSS>
               ===END_FILE===
            2. Give every interactive input, select, button, error banner, and output container a clear `id`.
            3. Include `<script src="storage.js"></script>` and `<script src="app.js"></script>` at bottom of `<body>`.
            4. Zero API keys, zero eval(), zero http:// external URLs.
        """.trimIndent()

        val feRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.FRONTEND_AGENT,
            prompt = frontendPrompt,
            expectedFiles = listOf("index.html", "styles.css"),
            maxTokens = 2200
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = feRes.first
        if (feRes.second.isEmpty()) {
            return stateCoordinator.failRunAndHoldProject(
                ctx,
                session.stage,
                FactoryAgentRole.FRONTEND_AGENT,
                "Frontend Team did not return structured ===FILE: index.html=== / ===FILE: styles.css=== artifacts."
            )
        }
        persistAndCheckpoint(session, feRes.second)
        return null
    }

    private suspend fun generateWebDatabaseTeam(session: CodeGenSession): FactoryProjectRun? {
        val ctx = session.ctx
        if ("storage.js" in session.accumulatedFiles) return null
        val storagePrompt = """
            You are GYAMA's Database & Persistence Specialist Team.
            Generate ONLY `storage.js` for "${ctx.project.name}" (${session.reqContext}).
            Rules:
            1. Implement browser `localStorage` persistence using `localStorage.getItem` and `localStorage.setItem`.
            2. Wrap `JSON.parse` inside `try { ... } catch (e) { ... }` with safe fallback defaults.
            3. Export clean top-level helper functions for saving/loading app state/history/records.
            4. Zero API keys, zero eval().
            Output ONLY using EXACT markers:
            ===FILE: storage.js===
            <complete storage.js>
            ===END_FILE===
        """.trimIndent()

        val dbRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.DATABASE_AGENT,
            prompt = storagePrompt,
            expectedFiles = listOf("storage.js"),
            maxTokens = 1024
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = dbRes.first
        if ("storage.js" !in dbRes.second) {
            return stateCoordinator.failRunAndHoldProject(
                ctx,
                session.stage,
                FactoryAgentRole.DATABASE_AGENT,
                "Database Team did not return valid ===FILE: storage.js=== module."
            )
        }
        persistAndCheckpoint(session, dbRes.second)
        return null
    }

    private suspend fun generateWebBackendTeam(session: CodeGenSession): FactoryProjectRun? {
        val ctx = session.ctx
        if ("app.js" in session.accumulatedFiles) return null
        val htmlContent = session.accumulatedFiles["index.html"].orEmpty()
        val htmlIds = extractHtmlIds(htmlContent)
        val inlineCalls = extractInlineHandlerNames(htmlContent)
        val storageFns = extractJsFunctionSignatures(session.accumulatedFiles["storage.js"].orEmpty())
        val domainGuidance = if (ctx.isCrudDomain) {
            "Implement full create/add, edit/update, toggle/complete, delete/remove, and render functions plus empty-input `.trim()` validation."
        } else {
            "Implement accurate domain formulas/conversions, modular calculation functions, interactive event listeners (input/change/click/submit), live DOM updates, and numeric validation (`isNaN` / `Number.isFinite` / `parseFloat`). Keep units, categories, and math scientifically accurate."
        }
        val backendPrompt = """
            You are GYAMA's Backend & Domain Logic Specialist Team.
            Generate ONLY `app.js` for:
            Project: ${ctx.project.name} (${ctx.project.description})
            Requirements: ${session.reqContext}
            ${session.featureHint}

            Exact Contracts (MUST match 100%):
            - HTML DOM IDs defined in index.html: ${htmlIds.joinToString(", ").ifBlank { "none detected" }}
            - Every `document.getElementById('...')` or `querySelector('#...')` MUST use ONLY IDs from the list above!
            ${if (inlineCalls.isNotEmpty()) "- Inline HTML handlers you MUST define as functions: ${inlineCalls.joinToString(", ")}\n" else ""}- Functions already defined in storage.js: ${storageFns.joinToString(", ").ifBlank { "check storage.js" }}

            Logic & Quality Requirements:
            1. $domainGuidance
            2. Show clear visible validation errors in the UI error element whenever input is empty or invalid.
            3. Include an `escapeHtml(text)` helper (or `.textContent`) for XSS-safe DOM rendering.
            4. Ensure all quotes, template strings, regex literals, braces, and parentheses are properly balanced.
            5. Zero API keys, zero `eval()`, zero `http://` URLs.

            Output ONLY using EXACT markers:
            ===FILE: app.js===
            <complete app.js>
            ===END_FILE===
        """.trimIndent()

        val beRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.BACKEND_AGENT,
            prompt = backendPrompt,
            expectedFiles = listOf("app.js"),
            maxTokens = 2600
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = beRes.first
        if ("app.js" !in beRes.second) {
            return stateCoordinator.failRunAndHoldProject(
                ctx,
                session.stage,
                FactoryAgentRole.BACKEND_AGENT,
                "Backend Team did not return valid ===FILE: app.js=== module."
            )
        }
        persistAndCheckpoint(session, beRes.second)
        return null
    }

    private suspend fun generateWebQaTeam(session: CodeGenSession): FactoryProjectRun? {
        val ctx = session.ctx
        if ("tests/tests.json" in session.accumulatedFiles && "tests/run_tests.html" in session.accumulatedFiles) return null
        val storageFns = extractJsFunctionSignatures(session.accumulatedFiles["storage.js"].orEmpty())
        val appFns = extractJsFunctionSignatures(session.accumulatedFiles["app.js"].orEmpty()).take(10)
        val qaPrompt = """
            You are GYAMA's QA & Test Engineering Team.
            Generate ONLY `tests/tests.json` and `tests/run_tests.html` for "${ctx.project.name}" (${session.reqContext}).
            Available storage.js functions: ${storageFns.joinToString(", ").ifBlank { "localStorage helpers" }}
            Available app.js functions: ${appFns.joinToString(", ").ifBlank { "app handlers" }}

            Rules:
            1. `tests/tests.json`: valid JSON object containing `"testCases"` array with at least 4 realistic domain test cases (`id`, `name`, `expected`).
            2. `tests/run_tests.html`: standalone browser HTML test runner with `<pre id="results"></pre>`, `<script src="../storage.js"></script>`, and inline `<script>` defining `function assert(cond, msg)` and verifying exported functions & edge cases cleanly without depending on missing DOM nodes.
            3. Output ONLY using EXACT markers:
               ===FILE: tests/tests.json===
               <valid JSON>
               ===END_FILE===
               ===FILE: tests/run_tests.html===
               <complete HTML test runner>
               ===END_FILE===
        """.trimIndent()

        val qaRes = runStructuredTeamCall(
            session = session,
            role = FactoryAgentRole.QA_AGENT,
            prompt = qaPrompt,
            expectedFiles = listOf("tests/tests.json", "tests/run_tests.html"),
            maxTokens = 2200
        ).getOrElse { return ctx.run }
        session.lastProviderLabel = qaRes.first
        if (qaRes.second.isNotEmpty()) {
            persistAndCheckpoint(session, qaRes.second)
        }
        return null
    }

    private suspend fun persistAndCheckpoint(
        session: CodeGenSession,
        files: Map<String, String>
    ) {
        for ((relPath, content) in files) {
            if (content.isNotBlank()) {
                workspaceManager.writeWorkspaceFile(session.ctx.workspaceDir, relPath, content).onSuccess {
                    session.accumulatedFiles[relPath] = content
                }
            }
        }
        val inv = workspaceManager.listWorkspaceFiles(session.ctx.workspaceDir)
        stateCoordinator.updateRun(session.ctx) { it.copy(artifacts = inv) }
    }

    private suspend fun runStructuredTeamCall(
        session: CodeGenSession,
        role: FactoryAgentRole,
        prompt: String,
        expectedFiles: List<String>,
        maxTokens: Int
    ): Result<Pair<String, Map<String, String>>> {
        val ctx = session.ctx
        val firstOutcome = aiProviderRepository.executeAgentPrompt(
            AiRequest(prompt, taskType = AiTaskType.PROJECT_PLANNING, allowBillableExecution = false, maxTokens = maxTokens)
        )
        return when (firstOutcome) {
            is AiRoutingOutcome.Failure -> {
                stateCoordinator.handleAiFailure(ctx, session.stage, role, firstOutcome)
                Result.failure(IllegalStateException("ABORT_AI_FAILURE"))
            }
            is AiRoutingOutcome.Success -> {
                stateCoordinator.recordAgentAiMetrics(ctx, role, firstOutcome)
                val firstLabel = "${firstOutcome.response.providerName}/${firstOutcome.response.modelId}"
                val firstFiles = FactoryCodeRepairEngine.extractMarkedFiles(
                    text = firstOutcome.response.text,
                    expectedFiles = expectedFiles
                )
                if (firstFiles.isNotEmpty()) {
                    Result.success(firstLabel to firstFiles)
                } else {
                    retryStructuredTeamCall(session, role, expectedFiles, maxTokens, firstOutcome.response.modelId)
                }
            }
        }
    }

    private suspend fun retryStructuredTeamCall(
        session: CodeGenSession,
        role: FactoryAgentRole,
        expectedFiles: List<String>,
        maxTokens: Int,
        excludedModelId: String
    ): Result<Pair<String, Map<String, String>>> {
        val ctx = session.ctx
        val teamName = when (role) {
            FactoryAgentRole.FRONTEND_AGENT -> "Frontend Specialist Team"
            FactoryAgentRole.DATABASE_AGENT -> "Database & Persistence Specialist Team"
            FactoryAgentRole.BACKEND_AGENT -> "Backend & Domain Logic Specialist Team"
            FactoryAgentRole.QA_AGENT -> "QA & Test Engineering Team"
            else -> role.titleEn
        }
        val strictFormatPrompt = """
            You are GYAMA's $teamName (Strict Format Retry).
            Your previous output did not follow the exact file markers.
            Re-output ONLY complete source files for "${ctx.project.name}" (${session.reqContext}) with ZERO conversational prose before or after.
            Use exact markers for EVERY requested file:
            ${expectedFiles.joinToString("\n") { "===FILE: $it===\n<complete source for $it>\n===END_FILE===" }}
        """.trimIndent()

        var retryOutcome = aiProviderRepository.executeAgentPrompt(
            AiRequest(
                prompt = strictFormatPrompt,
                taskType = AiTaskType.PROJECT_PLANNING,
                allowBillableExecution = false,
                maxTokens = maxTokens,
                excludedModelIds = setOf(excludedModelId)
            )
        )
        if (retryOutcome is AiRoutingOutcome.Failure && retryOutcome.errorKey == "ai_no_ready_provider") {
            retryOutcome = aiProviderRepository.executeAgentPrompt(
                AiRequest(
                    prompt = strictFormatPrompt,
                    taskType = AiTaskType.PROJECT_PLANNING,
                    allowBillableExecution = false,
                    maxTokens = maxTokens
                )
            )
        }
        return when (retryOutcome) {
            is AiRoutingOutcome.Failure -> {
                stateCoordinator.handleAiFailure(ctx, session.stage, role, retryOutcome)
                Result.failure(IllegalStateException("ABORT_AI_FAILURE"))
            }
            is AiRoutingOutcome.Success -> {
                stateCoordinator.recordAgentAiMetrics(ctx, role, retryOutcome)
                val label = "${retryOutcome.response.providerName}/${retryOutcome.response.modelId}"
                val files = FactoryCodeRepairEngine.extractMarkedFiles(
                    text = retryOutcome.response.text,
                    expectedFiles = expectedFiles
                )
                Result.success(label to files)
            }
        }
    }

    private fun extractHtmlIds(html: String): List<String> =
        Regex("""\bid\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()

    private fun extractInlineHandlerNames(html: String): List<String> =
        Regex("""\bon[a-z]+\s*=\s*["']\s*([A-Za-z_$][A-Za-z0-9_$]*)\s*\(""", RegexOption.IGNORE_CASE)
            .findAll(html)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .toList()

    private fun extractJsFunctionSignatures(js: String): List<String> =
        Regex("""\bfunction\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*\(([^)]*)\)""")
            .findAll(js)
            .map { "${it.groupValues[1]}(${it.groupValues[2].trim()})" }
            .distinct()
            .toList()

    private fun isAllowedPathForPlatform(path: String, targetPlatform: TargetRuntimePlatform): Boolean {
        val lower = path.lowercase()
        return when (targetPlatform) {
            TargetRuntimePlatform.PORTABLE_WEB_APP ->
                !lower.endsWith(".kt") && !lower.endsWith(".kts") && !lower.endsWith(".py") && !lower.endsWith("androidmanifest.xml")
            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN ->
                !lower.endsWith(".html") && !lower.endsWith(".css") && !lower.endsWith(".js") && !lower.endsWith(".py")
            TargetRuntimePlatform.PYTHON_CLI_DESKTOP ->
                !lower.endsWith(".html") && !lower.endsWith(".css") && !lower.endsWith(".js") && !lower.endsWith(".kt") && !lower.endsWith(".kts") && !lower.endsWith("androidmanifest.xml")
            TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION -> true
        }
    }
}
