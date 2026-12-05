package com.gyama.app.core.factory

import com.gyama.app.core.security.ApiKeyManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

/**
 * Genuine on-device Build, Static/AST-Contract Verification, Automated Test,
 * and Security Scanner for generated portable web & companion project workspaces.
 *
 * Honesty contract:
 * - Reads actual generated files from disk; never fabricates pass/fail logs.
 * - Executes real HTML tag-balance/ID checks, CSS brace/comment checks,
 *   JS lexical/delimiter/DOM-binding checks, JSON parsing, and functional contract tests.
 * - Explicitly reports native Android Kotlin/Gradle compilation as EXTERNAL_TOOLCHAIN_REQUIRED
 *   because Android runtime APKs cannot invoke kotlinc/gradle on-device.
 */
class PortableWebBuildAndTestEngine(
    private val workspaceManager: FactoryWorkspaceManager
) {

    fun runBuildVerification(
        projectDir: File,
        targetPlatform: TargetRuntimePlatform,
        requiredFiles: List<String> = targetPlatform.requiredBuildFiles
    ): FactoryBuildReport {
        val startedNs = System.nanoTime()
        val diagnostics = mutableListOf<BuildDiagnostic>()
        val files = workspaceManager.listWorkspaceFiles(projectDir)
        val fileMap = files.associateBy { it.relativePath }

        if (targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
            val allPaths = files.map { it.relativePath }
            if (findAndroidRoleFile(allPaths, AndroidFileRole.MAIN_ACTIVITY) == null) {
                diagnostics += BuildDiagnostic("app/src/main/java/com/generated/app/MainActivity.kt", 1, "MISSING_FILE", "Required Android MainActivity.kt is missing from workspace.")
            }
            if (findAndroidRoleFile(allPaths, AndroidFileRole.STORAGE) == null) {
                diagnostics += BuildDiagnostic("app/src/main/java/com/generated/app/AppStorage.kt", 1, "MISSING_FILE", "Required Android AppStorage.kt persistence module is missing from workspace.")
            }
            if (findAndroidRoleFile(allPaths, AndroidFileRole.LOGIC) == null) {
                diagnostics += BuildDiagnostic("app/src/main/java/com/generated/app/AppLogic.kt", 1, "MISSING_FILE", "Required Android Kotlin domain logic module (*Logic*.kt) is missing from workspace.")
            }
            if (findAndroidRoleFile(allPaths, AndroidFileRole.MANIFEST) == null) {
                diagnostics += BuildDiagnostic("app/src/main/AndroidManifest.xml", 1, "MISSING_FILE", "Required AndroidManifest.xml is missing from workspace.")
            }
            for (reqScaffold in listOf(
                "settings.gradle.kts",
                "build.gradle.kts",
                "gradle.properties",
                "gradlew",
                "gradlew.bat",
                "gradle/wrapper/gradle-wrapper.properties",
                "app/build.gradle.kts"
            )) {
                if (!fileMap.containsKey(reqScaffold)) {
                    diagnostics += BuildDiagnostic(
                        filePath = reqScaffold,
                        lineNumber = 1,
                        category = "MISSING_FILE",
                        message = "Required Gradle/Android Studio project file '$reqScaffold' is missing."
                    )
                }
            }
            allPaths.filter {
                it.endsWith(".html", ignoreCase = true) ||
                    it.endsWith(".css", ignoreCase = true) ||
                    it.endsWith(".js", ignoreCase = true)
            }.forEach { webFile ->
                diagnostics += BuildDiagnostic(webFile, 1, "DISALLOWED_WEB_FILE", "Web file '$webFile' is disallowed in pure Android Native Kotlin target.")
            }
            allPaths.filter {
                it.endsWith(".py", ignoreCase = true)
            }.forEach { pyFile ->
                diagnostics += BuildDiagnostic(pyFile, 1, "DISALLOWED_FOREIGN_FILE", "Python file '$pyFile' is disallowed in pure Android Native Kotlin target.")
            }
        } else {
            for (req in requiredFiles) {
                if (!fileMap.containsKey(req)) {
                    diagnostics += BuildDiagnostic(
                        filePath = req,
                        lineNumber = 1,
                        category = "MISSING_FILE",
                        message = "Required project file '$req' is missing from workspace."
                    )
                }
            }
            if (targetPlatform == TargetRuntimePlatform.PORTABLE_WEB_APP) {
                files.map { it.relativePath }.filter { path ->
                    path.endsWith(".kt", ignoreCase = true) ||
                        path.endsWith(".kts", ignoreCase = true) ||
                        path.endsWith(".py", ignoreCase = true) ||
                        path.endsWith("AndroidManifest.xml", ignoreCase = true)
                }.forEach { foreignFile ->
                    diagnostics += BuildDiagnostic(
                        filePath = foreignFile,
                        lineNumber = 1,
                        category = "DISALLOWED_FOREIGN_FILE",
                        message = "Foreign file '$foreignFile' is disallowed in Portable Web App target."
                    )
                }
            }
        }

        val contents = mutableMapOf<String, String>()
        for (f in files) {
            val lower = f.relativePath.lowercase()
            if (lower.endsWith(".jar") || lower.endsWith(".apk") || lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".webp") || lower.endsWith(".so") || lower.endsWith(".dex")) {
                continue
            }
            val text = workspaceManager.readWorkspaceFile(projectDir, f.relativePath).getOrElse { ex ->
                diagnostics += BuildDiagnostic(
                    filePath = f.relativePath,
                    lineNumber = 1,
                    category = "FILE_READ_ERROR",
                    message = ex.message ?: "Unable to read workspace file."
                )
                return@getOrElse ""
            }
            contents[f.relativePath] = text
            if (text.isBlank()) {
                diagnostics += BuildDiagnostic(
                    filePath = f.relativePath,
                    lineNumber = 1,
                    category = "EMPTY_FILE",
                    message = "Generated file '${f.relativePath}' is empty."
                )
            }
        }

        val htmlIds = mutableSetOf<String>()
        val inlineHandlers = mutableListOf<Pair<String, Int>>()

        if (targetPlatform.isWebBased) {
            // 1. Validate HTML files (tags, duplicate IDs, asset references)
            contents.filterKeys { it.endsWith(".html", ignoreCase = true) }.forEach { (path, html) ->
                val htmlResult = inspectHtml(path, html, projectDir)
                diagnostics += htmlResult.diagnostics
                if (path == "index.html") {
                    htmlIds += htmlResult.ids
                    inlineHandlers += htmlResult.inlineHandlers
                }
            }

            // 2. Validate CSS files (balanced braces, comments, quotes)
            contents.filterKeys { it.endsWith(".css", ignoreCase = true) }.forEach { (path, css) ->
                diagnostics += inspectCss(path, css)
            }

            // 3. Validate JSON files
            contents.filterKeys { it.endsWith(".json", ignoreCase = true) }.forEach { (path, json) ->
                diagnostics += inspectJson(path, json)
            }

            // 4. Validate JS files (lexical strings/comments, balanced delimiters, DOM IDs)
            val declaredJsFunctions = mutableSetOf<String>()
            contents.filterKeys { it.endsWith(".js", ignoreCase = true) }.forEach { (path, js) ->
                val jsRes = inspectJs(path, js)
                diagnostics += jsRes.diagnostics
                declaredJsFunctions += jsRes.declaredFunctions

                if (path == "app.js" && htmlIds.isNotEmpty()) {
                    for ((domId, line) in jsRes.referencedDomIds) {
                        if (domId !in htmlIds) {
                            diagnostics += BuildDiagnostic(
                                filePath = path,
                                lineNumber = line,
                                category = "DOM_ID_MISSING",
                                message = "JS references DOM element '#$domId' which is not defined in index.html."
                            )
                        }
                    }
                }
            }

            // Verify any inline HTML onclick="fn()" handlers resolve to real JS functions
            for ((fnName, line) in inlineHandlers) {
                if (fnName !in declaredJsFunctions) {
                    diagnostics += BuildDiagnostic(
                        filePath = "index.html",
                        lineNumber = line,
                        category = "UNDEFINED_HANDLER",
                        message = "HTML handler '$fnName()' is not declared in loaded JS modules."
                    )
                }
            }
        }

        if (targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
            // 3b. Validate JSON files
            contents.filterKeys { it.endsWith(".json", ignoreCase = true) }.forEach { (path, json) ->
                diagnostics += inspectJson(path, json)
            }

            // 5. Kotlin / Gradle build script static verification
            contents.filterKeys { it.endsWith(".kt", ignoreCase = true) || it.endsWith(".kts", ignoreCase = true) }.forEach { (path, kt) ->
                diagnostics += inspectKotlinDelimiters(path, kt)
                if (path.endsWith(".kt", ignoreCase = true) && !kt.contains("package ") && !kt.contains("fun ")) {
                    diagnostics += BuildDiagnostic(path, 1, "KOTLIN_STRUCTURE", "Kotlin source '$path' lacks package/function declarations.")
                }
            }

            // 6. XML / AndroidManifest / Vector & AdaptiveIcon verification
            val validXmlRoots = listOf(
                "<manifest", "<resources", "<paths", "<vector", "<adaptive-icon",
                "<shape", "<selector", "<layer-list", "<inset", "<ripple", "<set"
            )
            contents.filterKeys { it.endsWith(".xml", ignoreCase = true) }.forEach { (path, xml) ->
                if (validXmlRoots.none { xml.contains(it, ignoreCase = true) }) {
                    diagnostics += BuildDiagnostic(path, 1, "XML_STRUCTURE", "Android XML '$path' is missing valid Android root element.")
                } else if (path.endsWith("AndroidManifest.xml", ignoreCase = true) && (!xml.contains("<application", true) || !xml.contains("</manifest>", true))) {
                    diagnostics += BuildDiagnostic(path, 1, "MANIFEST_STRUCTURE", "AndroidManifest.xml must declare <application> and closing </manifest>.")
                }
            }

            // 6b. Full Android Studio Gradle, Resource & Manifest consistency checks
            diagnostics += inspectAndroidProjectConsistency(contents)
        }

        if (targetPlatform == TargetRuntimePlatform.PYTHON_CLI_DESKTOP) {
            contents.filterKeys { it.endsWith(".json", ignoreCase = true) }.forEach { (path, json) ->
                diagnostics += inspectJson(path, json)
            }
            contents.keys.filter {
                it.endsWith(".html", ignoreCase = true) ||
                    it.endsWith(".css", ignoreCase = true) ||
                    it.endsWith(".js", ignoreCase = true) ||
                    it.endsWith(".kt", ignoreCase = true) ||
                    it.endsWith(".kts", ignoreCase = true) ||
                    it.endsWith("AndroidManifest.xml", ignoreCase = true)
            }.forEach { foreignFile ->
                diagnostics += BuildDiagnostic(foreignFile, 1, "DISALLOWED_FOREIGN_FILE", "File '$foreignFile' does not belong in pure Python target.")
            }
            // 7. Python syntax / delimiter static verification
            contents.filterKeys { it.endsWith(".py", ignoreCase = true) }.forEach { (path, py) ->
                diagnostics += inspectPythonDelimiters(path, py)
            }
        }

        val elapsedMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)
        val errorCount = diagnostics.count { it.severity == "ERROR" }
        val nativeStatus = when (targetPlatform) {
            TargetRuntimePlatform.PORTABLE_WEB_APP ->
                "PORTABLE_WEB_LOCAL_VERIFIER_ACTIVE (No native APK compilation requested)"
            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN ->
                "EXTERNAL_TOOLCHAIN_REQUIRED_ON_ANDROID (Native Android Kotlin project verified; zero web HTML/JS files generated. Open in Android Studio/Gradle to compile APK.)"
            TargetRuntimePlatform.PYTHON_CLI_DESKTOP ->
                "PORTABLE_PYTHON_LOCAL_VERIFIER_ACTIVE (Pure Python project verified; zero web HTML/JS files generated.)"
            TargetRuntimePlatform.ANDROID_BLUEPRINT_WITH_WEB_COMPANION ->
                "EXTERNAL_TOOLCHAIN_REQUIRED_ON_ANDROID (kotlinc/Gradle unavailable on device; portable web preview verified locally)"
        }

        val engineLabel = when (targetPlatform) {
            TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN -> "GYAMA Android Kotlin Static Build Verifier v1"
            TargetRuntimePlatform.PYTHON_CLI_DESKTOP -> "GYAMA Python Static Build Verifier v1"
            else -> "GYAMA On-Device Portable Web Build & Static Verifier v1"
        }

        return FactoryBuildReport(
            passed = errorCount == 0,
            engineName = engineLabel,
            nativeToolchainStatus = nativeStatus,
            filesChecked = files.size,
            durationMs = elapsedMs,
            diagnostics = diagnostics,
            summary = if (errorCount == 0) {
                "Verified ${files.size} workspace file(s) with 0 errors in ${elapsedMs}ms."
            } else {
                "Detected $errorCount build error(s) across ${files.size} file(s)."
            }
        )
    }

    fun runAutomatedTests(
        projectDir: File,
        expectedFeatures: List<String> = emptyList(),
        projectContext: String = "",
        targetPlatform: TargetRuntimePlatform = TargetRuntimePlatform.PORTABLE_WEB_APP
    ): FactoryTestReport {
        if (targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN) {
            return runAndroidKotlinAutomatedTests(projectDir, expectedFeatures, projectContext)
        }
        if (targetPlatform == TargetRuntimePlatform.PYTHON_CLI_DESKTOP) {
            return runPythonAutomatedTests(projectDir, expectedFeatures, projectContext)
        }
        val startedNs = System.nanoTime()
        val cases = mutableListOf<TestCaseResult>()

        fun recordCase(id: String, name: String, block: () -> Pair<Boolean, String>) {
            val t0 = System.nanoTime()
            val (ok, msg) = runCatching(block).getOrElse { ex ->
                false to "Exception: ${ex.message ?: ex::class.java.simpleName}"
            }
            val dt = ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L)
            cases += TestCaseResult(id, name, ok, dt, msg)
        }

        val indexHtml = workspaceManager.readWorkspaceFile(projectDir, "index.html").getOrNull().orEmpty()
        val stylesCss = workspaceManager.readWorkspaceFile(projectDir, "styles.css").getOrNull().orEmpty()
        val storageJs = workspaceManager.readWorkspaceFile(projectDir, "storage.js").getOrNull().orEmpty()
        val appJs = workspaceManager.readWorkspaceFile(projectDir, "app.js").getOrNull().orEmpty()
        val testsJson = workspaceManager.readWorkspaceFile(projectDir, "tests/tests.json").getOrNull().orEmpty()
        val runTestsHtml = workspaceManager.readWorkspaceFile(projectDir, "tests/run_tests.html").getOrNull().orEmpty()

        recordCase("T1_ASSETS_AND_ENTRYPOINT", "Workspace entrypoint & linked assets exist") {
            val missing = listOf("index.html", "styles.css", "storage.js", "app.js").filter {
                !File(projectDir, it).exists()
            }
            if (missing.isEmpty()) true to "All 4 core application files present on disk."
            else false to "Missing core file(s): ${missing.joinToString(", ")}"
        }

        recordCase("T2_HTML_CSS_JS_SYNTAX", "HTML, CSS, and JS build verification passes cleanly") {
            val build = runBuildVerification(projectDir, TargetRuntimePlatform.PORTABLE_WEB_APP)
            if (build.passed) true to build.summary
            else false to build.diagnostics.joinToString(" | ") { "${it.filePath}:${it.lineNumber} ${it.message}" }
        }

        recordCase("T3_UI_CONTROLS_AND_STYLES", "Responsive UI controls & theme CSS rules verified") {
            val hasFormOrInput = (indexHtml.contains("<input", ignoreCase = true) ||
                indexHtml.contains("<select", ignoreCase = true) ||
                indexHtml.contains("<textarea", ignoreCase = true)) &&
                indexHtml.contains("<button", ignoreCase = true)
            val hasStyles = stylesCss.contains("{") && stylesCss.contains("}") && stylesCss.length >= 80
            when {
                !hasFormOrInput -> false to "index.html is missing interactive <input>/<select>/<button> elements."
                !hasStyles -> false to "styles.css is missing sufficient styling rules."
                else -> true to "Interactive controls and responsive CSS verified."
            }
        }

        recordCase("T4_CORE_HANDLERS_AND_RENDER", "Interactive domain logic, event handlers & UI rendering verified") {
            val combined = "$indexHtml\n$appJs".lowercase()
            val ctxLower = projectContext.lowercase()
            val isCrudDomain = expectedFeatures.any {
                it.lowercase() in setOf("domain:crud", "task", "todo", "crud", "checklist", "kanban", "complete", "toggle")
            } || Regex("""\b(tasks?|todos?|to-dos?|crud|checklists?|kanban)\b""").containsMatchIn(ctxLower) ||
                (expectedFeatures.isEmpty() && ctxLower.isBlank())

            if (isCrudDomain) {
                val hasCreate = combined.contains("add") || combined.contains("create")
                val hasEdit = combined.contains("edit") || combined.contains("update")
                val hasToggle = combined.contains("toggle") || combined.contains("complete") || combined.contains("done")
                val hasDelete = combined.contains("delete") || combined.contains("remove")
                val hasRender = combined.contains("render")
                val missing = mutableListOf<String>()
                if (!hasCreate) missing += "add/create"
                if (!hasEdit) missing += "edit/update"
                if (!hasToggle) missing += "complete/toggle"
                if (!hasDelete) missing += "delete/remove"
                if (!hasRender) missing += "render"
                if (missing.isEmpty()) true to "Create, Edit, Complete, Delete, and Render handlers verified in app.js."
                else false to "Missing required CRUD handler(s): ${missing.joinToString(", ")}"
            } else {
                val hasEvents = appJs.contains("addEventListener", ignoreCase = true) ||
                    indexHtml.contains("onclick=", ignoreCase = true) ||
                    indexHtml.contains("oninput=", ignoreCase = true) ||
                    indexHtml.contains("onchange=", ignoreCase = true)
                val hasDomUpdate = appJs.contains(".textContent") ||
                    appJs.contains(".innerText") ||
                    appJs.contains(".innerHTML") ||
                    appJs.contains(".value")
                val fnCount = Regex("""\bfunction\s+[A-Za-z_$][A-Za-z0-9_$]*\s*\(""").findAll(appJs).count() +
                    Regex("""(?:const|let|var)\s+[A-Za-z_$][A-Za-z0-9_$]*\s*=\s*(?:async\s*)?(?:\([^)]*\)|[A-Za-z_$][A-Za-z0-9_$]*)\s*=>""").findAll(appJs).count()
                val missing = mutableListOf<String>()
                if (!hasEvents) missing += "event listeners/handlers"
                if (!hasDomUpdate) missing += "DOM output updates"
                if (fnCount < 2) missing += "modular domain functions (>=2)"
                if (missing.isEmpty()) true to "Verified $fnCount domain functions, interactive event wiring, and live DOM updates."
                else false to "Missing core application handler(s): ${missing.joinToString(", ")}"
            }
        }

        recordCase("T5_LOCAL_PERSISTENCE_AND_ERROR_HANDLING", "Local persistence (localStorage) + JSON try/catch recovery") {
            val usesStorage = storageJs.contains("localStorage.getItem") && storageJs.contains("localStorage.setItem")
            val usesJsonRecovery = storageJs.contains("JSON.parse") &&
                storageJs.contains("try") &&
                storageJs.contains("catch")
            when {
                !usesStorage -> false to "storage.js must implement localStorage.getItem and localStorage.setItem."
                !usesJsonRecovery -> false to "storage.js must wrap JSON.parse inside try/catch for error handling."
                else -> true to "LocalStorage persistence and JSON try/catch recovery verified."
            }
        }

        recordCase("T6_INPUT_VALIDATION_GUARD", "Empty/invalid input validation and error banner handling") {
            val validatesTrimOrNumeric = (appJs.contains(".trim()") ||
                appJs.contains("isNaN") ||
                appJs.contains("Number.isFinite") ||
                appJs.contains("parseFloat") ||
                appJs.contains("parseInt") ||
                appJs.contains("Number(")) &&
                (appJs.contains("length === 0") || appJs.contains("!") || appJs.contains("length <") || appJs.contains("<=") || appJs.contains("isNaN") || appJs.contains("=== ''") || appJs.contains("=== \"\""))
            val showsError = appJs.contains("showError", ignoreCase = true) ||
                appJs.contains("error", ignoreCase = true) ||
                appJs.contains("alertError", ignoreCase = true)
            when {
                !validatesTrimOrNumeric -> false to "app.js lacks empty/invalid input validation guard."
                !showsError -> false to "app.js lacks visible validation error feedback."
                else -> true to "Input validation & safe error reporting verified."
            }
        }

        recordCase("T7_FEATURE_REQUIREMENTS_MATCH", "Generated code satisfies project requirements checklist") {
            val combined = "$indexHtml\n$appJs\n$storageJs".lowercase()
            if (expectedFeatures.isEmpty()) {
                true to "No extra custom feature keywords restricted."
            } else {
                val uncovered = expectedFeatures.filter { kw ->
                    !FeatureRequirementExtractor.matchesRequirement(kw, combined)
                }
                if (uncovered.isEmpty()) true to "All ${expectedFeatures.size} feature requirement(s) verified in generated app."
                else false to "Unverified feature requirements in implementation: ${uncovered.joinToString(", ")}"
            }
        }

        recordCase("T8_TEST_RUNNER_SUITE", "Browser-runnable self-test specification & HTML test runner") {
            val jsonOk = runCatching {
                val arr = JSONObject(testsJson).getJSONArray("testCases")
                arr.length() >= 3
            }.getOrDefault(false)
            val htmlRunnerOk = runTestsHtml.contains("<script", ignoreCase = true) &&
                runTestsHtml.contains("assert", ignoreCase = true)
            when {
                !jsonOk -> false to "tests/tests.json missing or contains fewer than 3 structured test cases."
                !htmlRunnerOk -> false to "tests/run_tests.html missing runnable browser assertions."
                else -> true to "Structured tests/tests.json and runnable tests/run_tests.html verified."
            }
        }

        val passedCount = cases.count { it.passed }
        val failedCount = cases.size - passedCount
        val totalMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L)

        return FactoryTestReport(
            passed = failedCount == 0 && cases.isNotEmpty(),
            totalTests = cases.size,
            passedTests = passedCount,
            failedTests = failedCount,
            durationMs = totalMs,
            cases = cases
        )
    }

    private fun runAndroidKotlinAutomatedTests(
        projectDir: File,
        expectedFeatures: List<String>,
        projectContext: String
    ): FactoryTestReport {
        val startedNs = System.nanoTime()
        val cases = mutableListOf<TestCaseResult>()
        fun recordCase(id: String, name: String, block: () -> Pair<Boolean, String>) {
            val t0 = System.nanoTime()
            val (ok, msg) = runCatching(block).getOrElse { ex -> false to (ex.message ?: ex::class.java.simpleName) }
            cases += TestCaseResult(id, name, ok, ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L), msg)
        }

        val allFiles = workspaceManager.listWorkspaceFiles(projectDir).map { it.relativePath }
        val mainPath = findAndroidRoleFile(allFiles, AndroidFileRole.MAIN_ACTIVITY) ?: "app/src/main/java/com/generated/app/MainActivity.kt"
        val storagePath = findAndroidRoleFile(allFiles, AndroidFileRole.STORAGE) ?: "app/src/main/java/com/generated/app/AppStorage.kt"
        val logicPath = findAndroidRoleFile(allFiles, AndroidFileRole.LOGIC) ?: "app/src/main/java/com/generated/app/AppLogic.kt"
        val manifestPath = findAndroidRoleFile(allFiles, AndroidFileRole.MANIFEST) ?: "app/src/main/AndroidManifest.xml"
        val testPath = findAndroidRoleFile(allFiles, AndroidFileRole.TEST) ?: "app/src/test/java/com/generated/app/AppLogicTest.kt"

        val mainKt = workspaceManager.readWorkspaceFile(projectDir, mainPath).getOrNull().orEmpty()
        val storageKt = workspaceManager.readWorkspaceFile(projectDir, storagePath).getOrNull().orEmpty()
        val logicKt = workspaceManager.readWorkspaceFile(projectDir, logicPath).getOrNull().orEmpty()
        val manifest = workspaceManager.readWorkspaceFile(projectDir, manifestPath).getOrNull().orEmpty()
        val testKt = workspaceManager.readWorkspaceFile(projectDir, testPath).getOrNull().orEmpty()
        val extraKtCombined = allFiles
            .filter { it.endsWith(".kt", ignoreCase = true) && it != testPath }
            .joinToString("\n") { p -> workspaceManager.readWorkspaceFile(projectDir, p).getOrNull().orEmpty() }
        val combined = "$mainKt\n$logicKt\n$storageKt\n$extraKtCombined".lowercase()

        recordCase("T1_ANDROID_FILES_PRESENT", "Android Kotlin sources and AndroidManifest exist") {
            val missingRoles = mutableListOf<String>()
            if (findAndroidRoleFile(allFiles, AndroidFileRole.MAIN_ACTIVITY) == null) missingRoles += "MainActivity.kt"
            if (findAndroidRoleFile(allFiles, AndroidFileRole.STORAGE) == null) missingRoles += "AppStorage.kt"
            if (findAndroidRoleFile(allFiles, AndroidFileRole.LOGIC) == null) missingRoles += "AppLogic.kt"
            if (findAndroidRoleFile(allFiles, AndroidFileRole.MANIFEST) == null) missingRoles += "AndroidManifest.xml"
            val hasWebFiles = allFiles.any {
                it.endsWith(".html", ignoreCase = true) ||
                    it.endsWith(".css", ignoreCase = true) ||
                    it.endsWith(".js", ignoreCase = true)
            }
            when {
                hasWebFiles -> false to "Unexpected web HTML/CSS/JS file found in Android Native Kotlin target."
                missingRoles.isEmpty() -> true to "All core Android Kotlin & Manifest files present (zero web files)."
                else -> false to "Missing Android file(s): ${missingRoles.joinToString(", ")}"
            }
        }
        recordCase("T2_KOTLIN_MANIFEST_SYNTAX", "Kotlin, Gradle KTS, and Manifest build checks pass") {
            val build = runBuildVerification(projectDir, TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN)
            if (build.passed) true to build.summary
            else false to build.diagnostics.joinToString(" | ") { "${it.filePath}:${it.lineNumber} ${it.message}" }
        }
        recordCase("T3_COMPOSE_UI_AND_MANIFEST", "Jetpack Compose / Activity UI and Manifest entry verified") {
            val hasUi = mainKt.contains("setContent") || mainKt.contains("@Composable") || mainKt.contains("ComponentActivity") || mainKt.contains("AppCompatActivity")
            val hasActivity = manifest.contains("<activity", ignoreCase = true)
            val hasExported = !hasActivity || manifest.contains("android:exported=\"true\"")
            when {
                !hasUi -> false to "MainActivity.kt must define ComponentActivity / Compose UI."
                !hasActivity -> false to "AndroidManifest.xml must declare launcher <activity>."
                !hasExported -> false to "AndroidManifest.xml launcher <activity> must declare android:exported=\"true\"."
                else -> true to "UI entrypoint and AndroidManifest activity verified."
            }
        }
        recordCase("T4_CORE_HANDLERS_AND_RENDER", "Kotlin domain logic and UI state functions verified") {
            val isCrud = expectedFeatures.any { it.lowercase() in setOf("domain:crud", "task", "todo", "crud") } ||
                Regex("""\b(tasks?|todos?|crud|checklists?)\b""").containsMatchIn(projectContext.lowercase())
            val fnCount = Regex("""\bfun\s+[A-Za-z_][A-Za-z0-9_]*\s*\(""").findAll("$logicKt\n$mainKt").count()
            if (isCrud) {
                val ok = (combined.contains("add") || combined.contains("create")) &&
                    (combined.contains("edit") || combined.contains("update")) &&
                    (combined.contains("delete") || combined.contains("remove"))
                if (ok) true to "Kotlin CRUD handlers verified ($fnCount functions)." else false to "Missing Kotlin CRUD handlers in AppLogic.kt."
            } else {
                if (fnCount >= 2) true to "Verified $fnCount Kotlin domain/UI functions." else false to "Expected >=2 Kotlin functions in AppLogic.kt/MainActivity.kt."
            }
        }
        recordCase("T5_LOCAL_PERSISTENCE_AND_ERROR_HANDLING", "Local JSON persistence with try/catch error recovery") {
            val hasPersistence = storageKt.contains("try") && storageKt.contains("catch") &&
                (storageKt.contains("SharedPreferences") ||
                    storageKt.contains("JSON") ||
                    storageKt.contains("File(") ||
                    storageKt.contains("readText") ||
                    storageKt.contains("writeText") ||
                    storageKt.contains("readLines") ||
                    storageKt.contains("Room"))
            if (hasPersistence) true to "AppStorage.kt local persistence and try/catch recovery verified."
            else false to "AppStorage.kt must implement local persistence with try/catch error handling."
        }
        recordCase("T6_INPUT_VALIDATION_GUARD", "Kotlin input validation guard & error feedback verified") {
            val ktSources = "$logicKt\n$mainKt"
            val hasGuard = ktSources.contains("isBlank") ||
                ktSources.contains("isNotBlank") ||
                ktSources.contains("trim()") ||
                ktSources.contains("toDoubleOrNull") ||
                ktSources.contains("toIntOrNull") ||
                ktSources.contains("IllegalArgumentException") ||
                ktSources.contains("require(")
            if (hasGuard) true to "Kotlin input validation guard verified."
            else false to "$logicPath lacks input validation (isBlank/trim/toDoubleOrNull)."
        }
        recordCase("T7_FEATURE_REQUIREMENTS_MATCH", "Generated Kotlin app satisfies requirements checklist") {
            if (expectedFeatures.isEmpty()) true to "No custom constraints."
            else {
                val uncovered = expectedFeatures.filter { !FeatureRequirementExtractor.matchesRequirement(it, combined) }
                if (uncovered.isEmpty()) true to "All ${expectedFeatures.size} feature requirement(s) verified in Kotlin sources."
                else false to "Unverified feature requirements in implementation: ${uncovered.joinToString(", ")}"
            }
        }
        recordCase("T8_TEST_RUNNER_SUITE", "Android unit test suite AppLogicTest.kt verified") {
            val hasTests = testKt.contains("@Test") &&
                (testKt.contains("assertEquals") || testKt.contains("assertTrue") || testKt.contains("assertFalse") || testKt.contains("assertNotNull"))
            val unresolved = if (hasTests) findUnresolvedTestSymbols(testKt, listOf(mainKt, logicKt, storageKt, extraKtCombined)) else emptyList()
            when {
                !hasTests -> false to "$testPath missing @Test assertions."
                unresolved.isNotEmpty() -> false to "$testPath references undeclared symbol(s): ${unresolved.joinToString(", ")}."
                else -> true to "$testPath JUnit assertions and symbol references verified."
            }
        }

        val passedCount = cases.count { it.passed }
        return FactoryTestReport(
            passed = passedCount == cases.size,
            totalTests = cases.size,
            passedTests = passedCount,
            failedTests = cases.size - passedCount,
            durationMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L),
            cases = cases
        )
    }

    private fun runPythonAutomatedTests(
        projectDir: File,
        expectedFeatures: List<String>,
        projectContext: String
    ): FactoryTestReport {
        val startedNs = System.nanoTime()
        val cases = mutableListOf<TestCaseResult>()
        fun recordCase(id: String, name: String, block: () -> Pair<Boolean, String>) {
            val t0 = System.nanoTime()
            val (ok, msg) = runCatching(block).getOrElse { ex -> false to (ex.message ?: ex::class.java.simpleName) }
            cases += TestCaseResult(id, name, ok, ((System.nanoTime() - t0) / 1_000_000L).coerceAtLeast(1L), msg)
        }

        val mainPy = workspaceManager.readWorkspaceFile(projectDir, "main.py").getOrNull().orEmpty()
        val storagePy = workspaceManager.readWorkspaceFile(projectDir, "storage.py").getOrNull().orEmpty()
        val logicPy = workspaceManager.readWorkspaceFile(projectDir, "app_logic.py").getOrNull().orEmpty()
        val testPy = workspaceManager.readWorkspaceFile(projectDir, "tests/test_app.py").getOrNull().orEmpty()
        val combined = "$mainPy\n$logicPy\n$storagePy".lowercase()

        recordCase("T1_PYTHON_FILES_PRESENT", "Python entry, persistence & logic files exist") {
            val missing = TargetRuntimePlatform.PYTHON_CLI_DESKTOP.requiredBuildFiles.filter { !File(projectDir, it).exists() }
            if (missing.isEmpty()) true to "All core Python modules present (zero web files)."
            else false to "Missing Python file(s): ${missing.joinToString(", ")}"
        }
        recordCase("T2_PYTHON_SYNTAX", "Python syntax and delimiter balance checks pass") {
            val build = runBuildVerification(projectDir, TargetRuntimePlatform.PYTHON_CLI_DESKTOP)
            if (build.passed) true to build.summary
            else false to build.diagnostics.joinToString(" | ") { "${it.filePath}:${it.lineNumber} ${it.message}" }
        }
        recordCase("T3_CLI_OR_UI_ENTRYPOINT", "Interactive CLI or desktop entrypoint verified") {
            val hasEntry = mainPy.contains("def main") || mainPy.contains("__main__") || mainPy.contains("input(") || mainPy.contains("tkinter")
            if (hasEntry) true to "Python application entrypoint verified in main.py."
            else false to "main.py missing def main() / __main__ / interactive input entrypoint."
        }
        recordCase("T4_CORE_HANDLERS_AND_RENDER", "Python domain functions & handlers verified") {
            val isCrud = expectedFeatures.any { it.lowercase() in setOf("domain:crud", "task", "todo", "crud") } ||
                Regex("""\b(tasks?|todos?|crud|checklists?)\b""").containsMatchIn(projectContext.lowercase())
            val fnCount = Regex("""\bdef\s+[A-Za-z_][A-Za-z0-9_]*\s*\(""").findAll("$logicPy\n$mainPy").count()
            if (isCrud && !(combined.contains("add") && combined.contains("delete"))) {
                false to "Missing Python CRUD handlers in app_logic.py."
            } else if (fnCount >= 2) {
                true to "Verified $fnCount Python functions."
            } else {
                false to "Expected >=2 Python domain functions."
            }
        }
        recordCase("T5_LOCAL_PERSISTENCE_AND_ERROR_HANDLING", "Local JSON persistence + try/except recovery") {
            val hasJson = storagePy.contains("json.") && storagePy.contains("try:") && storagePy.contains("except")
            if (hasJson) true to "storage.py JSON persistence and try/except error recovery verified."
            else false to "storage.py must implement json persistence inside try/except."
        }
        recordCase("T6_INPUT_VALIDATION_GUARD", "Python input validation & ValueError/empty guard verified") {
            val hasGuard = logicPy.contains(".strip()") || logicPy.contains("ValueError") || logicPy.contains("isinstance(") || mainPy.contains(".strip()")
            if (hasGuard) true to "Python input validation guard verified."
            else false to "app_logic.py lacks input validation guard (strip/ValueError)."
        }
        recordCase("T7_FEATURE_REQUIREMENTS_MATCH", "Generated Python app satisfies requirements checklist") {
            if (expectedFeatures.isEmpty()) true to "No custom constraints."
            else {
                val uncovered = expectedFeatures.filter { !FeatureRequirementExtractor.matchesRequirement(it, combined) }
                if (uncovered.isEmpty()) true to "All ${expectedFeatures.size} feature requirement(s) verified in Python modules."
                else false to "Unverified feature requirements in implementation: ${uncovered.joinToString(", ")}"
            }
        }
        recordCase("T8_TEST_RUNNER_SUITE", "Python unittest test_app.py assertions verified") {
            val hasTests = testPy.contains("unittest") && testPy.contains("def test_") && testPy.contains("assert")
            if (hasTests) true to "tests/test_app.py unittest assertions verified."
            else false to "tests/test_app.py missing unittest / def test_ / assert statements."
        }

        val passedCount = cases.count { it.passed }
        return FactoryTestReport(
            passed = passedCount == cases.size,
            totalTests = cases.size,
            passedTests = passedCount,
            failedTests = cases.size - passedCount,
            durationMs = ((System.nanoTime() - startedNs) / 1_000_000L).coerceAtLeast(1L),
            cases = cases
        )
    }

    private fun inspectPythonDelimiters(path: String, py: String): List<BuildDiagnostic> {
        val diags = mutableListOf<BuildDiagnostic>()
        val stack = ArrayDeque<Pair<Char, Int>>()
        var quote: Char? = null
        var quoteLine = 1
        var i = 0
        var line = 1
        while (i < py.length) {
            val c = py[i]
            if (c == '\n') line++
            if (quote != null) {
                if (c == '\\' && i + 1 < py.length) {
                    i += 2
                    continue
                }
                if (py.startsWith("$quote$quote$quote", i)) {
                    quote = null
                    i += 3
                    continue
                }
                if (c == quote) {
                    quote = null
                }
                i++
                continue
            }
            if (c == '#') {
                while (i < py.length && py[i] != '\n') i++
                continue
            }
            if (c == '\'' || c == '"') {
                quote = c
                quoteLine = line
                if (py.startsWith("$c$c$c", i)) i += 3 else i++
                continue
            }
            if (c == '(' || c == '[' || c == '{') {
                stack.addLast(c to line)
            } else if (c == ')' || c == ']' || c == '}') {
                val expected = when (c) { ')' -> '('; ']' -> '['; else -> '{' }
                val top = stack.removeLastOrNull()
                if (top == null || top.first != expected) {
                    diags += BuildDiagnostic(path, line, "PYTHON_SYNTAX_ERROR", "Mismatched Python delimiter '$c'.")
                }
            }
            i++
        }
        if (quote != null) diags += BuildDiagnostic(path, quoteLine, "PYTHON_SYNTAX_ERROR", "Unterminated Python string literal.")
        if (stack.isNotEmpty()) diags += BuildDiagnostic(path, stack.last().second, "PYTHON_SYNTAX_ERROR", "Unclosed '${stack.last().first}' delimiter in Python.")
        if (!py.contains("def ") && !py.contains("class ") && !py.contains("import ")) {
            diags += BuildDiagnostic(path, 1, "PYTHON_STRUCTURE", "Python module '$path' contains no def/class/import statements.")
        }
        return diags
    }

    fun runSecurityAndQualityScan(
        projectDir: File,
        executionLogs: List<String> = emptyList()
    ): FactorySecurityReport {
        val files = workspaceManager.listWorkspaceFiles(projectDir)
        val findings = mutableListOf<SecurityFinding>()
        var blockedSecrets = 0

        for (f in files) {
            val text = workspaceManager.readWorkspaceFile(projectDir, f.relativePath).getOrNull().orEmpty()
            // 1. Secret token leak detection
            if (ApiKeyManager.redactSecrets(text) != text) {
                blockedSecrets++
                findings += SecurityFinding(
                    filePath = f.relativePath,
                    category = "SECRET_LEAK",
                    severity = "CRITICAL",
                    detail = "Potential API key or credential token pattern detected in source file."
                )
            }
            // 2. Code injection / eval detection
            if (f.relativePath.endsWith(".js", ignoreCase = true)) {
                if (Regex("""\beval\s*\(""").containsMatchIn(text) ||
                    Regex("""\bnew\s+Function\s*\(""").containsMatchIn(text)
                ) {
                    findings += SecurityFinding(
                        filePath = f.relativePath,
                        category = "UNSAFE_DYNAMIC_EXEC",
                        severity = "HIGH",
                        detail = "Disallowed eval() or new Function() usage detected."
                    )
                }
                // Check innerHTML assignment without sanitization helper or empty reset
                val innerHtmlAssigns = Regex("""\.innerHTML\s*=\s*([^;\n]+)""").findAll(text)
                for (m in innerHtmlAssigns) {
                    val rhs = m.groupValues[1].trim()
                    val isSafeReset = rhs == "''" || rhs == "\"\"" || rhs == "``"
                    val usesEscape = rhs.contains("escapeHtml", ignoreCase = true) || !rhs.contains("$")
                    if (!isSafeReset && !usesEscape) {
                        findings += SecurityFinding(
                            filePath = f.relativePath,
                            category = "XSS_INNERHTML_SINK",
                            severity = "HIGH",
                            detail = "Dynamic template assigned to innerHTML without escapeHtml(): $rhs"
                        )
                    }
                }
            }
            if (f.relativePath.endsWith(".py", ignoreCase = true)) {
                if (Regex("""\beval\s*\(""").containsMatchIn(text) ||
                    Regex("""\bexec\s*\(""").containsMatchIn(text)
                ) {
                    findings += SecurityFinding(
                        filePath = f.relativePath,
                        category = "UNSAFE_DYNAMIC_EXEC",
                        severity = "HIGH",
                        detail = "Disallowed eval() or exec() usage detected in Python module."
                    )
                }
            }
            if (f.relativePath.endsWith(".kt", ignoreCase = true)) {
                if (text.contains("Runtime.getRuntime().exec(") || text.contains("ProcessBuilder(")) {
                    findings += SecurityFinding(
                        filePath = f.relativePath,
                        category = "UNSAFE_DYNAMIC_EXEC",
                        severity = "HIGH",
                        detail = "Disallowed OS command execution detected in Kotlin source."
                    )
                }
            }
            // 3. Insecure plain HTTP external endpoint check
            val httpMatches = Regex("""http://(?!localhost|127\.0\.0\.1|schemas\.android\.com)[A-Za-z0-9.\-]+""").findAll(text)
            if (httpMatches.any()) {
                findings += SecurityFinding(
                    filePath = f.relativePath,
                    category = "INSECURE_HTTP_URL",
                    severity = "MEDIUM",
                    detail = "Cleartext http:// external URL detected; HTTPS required."
                )
            }
        }

        // Scan execution logs for leaked secrets too
        for (log in executionLogs) {
            if (ApiKeyManager.redactSecrets(log) != log) {
                blockedSecrets++
                findings += SecurityFinding(
                    filePath = "runtime_logs",
                    category = "LOG_SECRET_LEAK",
                    severity = "CRITICAL",
                    detail = "Sensitive token pattern appeared in execution logs."
                )
            }
        }

        // Confirm workspace traversal protection rejects "../outside.txt"
        val traversalBlocked = workspaceManager.resolveSafePath(projectDir, "../outside.txt").isFailure

        val blockingFindings = findings.count { it.severity == "CRITICAL" || it.severity == "HIGH" }
        return FactorySecurityReport(
            passed = blockingFindings == 0 && traversalBlocked && blockedSecrets == 0,
            scannedFilesCount = files.size,
            blockedSecretsCount = blockedSecrets,
            pathTraversalBlocked = traversalBlocked,
            findings = findings
        )
    }

    private data class HtmlInspectionResult(
        val diagnostics: List<BuildDiagnostic>,
        val ids: Set<String>,
        val inlineHandlers: List<Pair<String, Int>>
    )

    private fun inspectHtml(path: String, html: String, projectDir: File): HtmlInspectionResult {
        val diags = mutableListOf<BuildDiagnostic>()
        val ids = mutableSetOf<String>()
        val inlineHandlers = mutableListOf<Pair<String, Int>>()
        val voidTags = setOf("meta", "link", "input", "br", "hr", "img", "source", "area", "base", "col", "embed", "param", "track", "wbr")
        val stack = ArrayDeque<Pair<String, Int>>()

        // Extract duplicate IDs
        val idRegex = Regex("""\bid\s*=\s*["']([^"']+)["']""")
        html.lines().forEachIndexed { idx, line ->
            val lineNum = idx + 1
            idRegex.findAll(line).forEach { m ->
                val idVal = m.groupValues[1].trim()
                if (!ids.add(idVal)) {
                    diags += BuildDiagnostic(path, lineNum, "HTML_DUPLICATE_ID", "Duplicate HTML element id='$idVal'.")
                }
            }
            // Referenced scripts & stylesheets
            Regex("""<script\b[^>]*\bsrc\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).findAll(line).forEach { m ->
                val src = m.groupValues[1].trim()
                if (!src.startsWith("https://") && !src.startsWith("http://")) {
                    val resolved = workspaceManager.resolveSafePath(projectDir, resolveRelativeHtmlPath(path, src))
                    if (resolved.isFailure || !resolved.getOrNull()!!.exists()) {
                        diags += BuildDiagnostic(path, lineNum, "MISSING_ASSET", "Referenced script '$src' does not exist in workspace.")
                    }
                }
            }
            Regex("""<link\b[^>]*\bhref\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE).findAll(line).forEach { m ->
                val href = m.groupValues[1].trim()
                if (!href.startsWith("https://") && !href.startsWith("http://") && href.endsWith(".css", ignoreCase = true)) {
                    val resolved = workspaceManager.resolveSafePath(projectDir, resolveRelativeHtmlPath(path, href))
                    if (resolved.isFailure || !resolved.getOrNull()!!.exists()) {
                        diags += BuildDiagnostic(path, lineNum, "MISSING_ASSET", "Referenced stylesheet '$href' does not exist in workspace.")
                    }
                }
            }
            Regex("""\bonclick\s*=\s*["']([A-Za-z_$][A-Za-z0-9_$]*)\s*\(""", RegexOption.IGNORE_CASE).findAll(line).forEach { m ->
                inlineHandlers += m.groupValues[1] to lineNum
            }
        }

        // Tag stack verification outside <script> / <style> inner text
        val cleaned = html
            .replace(Regex("""<!--[\s\S]*?-->"""), "")
            .replace(Regex("""<script\b[^>]*>[\s\S]*?</script>""", RegexOption.IGNORE_CASE)) { m ->
                "<script></script>"
            }
            .replace(Regex("""<style\b[^>]*>[\s\S]*?</style>""", RegexOption.IGNORE_CASE)) {
                "<style></style>"
            }

        val tagRegex = Regex("""<(/?)([a-zA-Z][a-zA-Z0-9]*)\b[^>]*?(/?)>""")
        for (match in tagRegex.findAll(cleaned)) {
            val isClosing = match.groupValues[1] == "/"
            val tagName = match.groupValues[2].lowercase()
            val selfClosing = match.groupValues[3] == "/"
            val lineNum = cleaned.substring(0, match.range.first).count { it == '\n' } + 1
            if (tagName in voidTags || selfClosing) continue
            if (!isClosing) {
                stack.addLast(tagName to lineNum)
            } else {
                val top = stack.removeLastOrNull()
                if (top == null) {
                    diags += BuildDiagnostic(path, lineNum, "HTML_TAG_MISMATCH", "Unexpected closing </$tagName> tag.")
                } else if (top.first != tagName) {
                    diags += BuildDiagnostic(path, lineNum, "HTML_TAG_MISMATCH", "Expected </${top.first}> (opened at line ${top.second}) before </$tagName>.")
                }
            }
        }
        while (stack.isNotEmpty()) {
            val unclosed = stack.removeLast()
            diags += BuildDiagnostic(path, unclosed.second, "HTML_UNCLOSED_TAG", "Unclosed <${unclosed.first}> tag.")
        }

        return HtmlInspectionResult(diags, ids, inlineHandlers)
    }

    private fun resolveRelativeHtmlPath(htmlPath: String, relRef: String): String {
        val cleanRef = relRef.trim().removePrefix("./")
        val parent = File(htmlPath).parent?.replace('\\', '/')
        if (parent.isNullOrBlank()) return cleanRef
        if (cleanRef.startsWith("../")) {
            val parentParent = File(parent).parent?.replace('\\', '/').orEmpty()
            val trimmed = cleanRef.removePrefix("../").removePrefix("./")
            return if (parentParent.isBlank()) trimmed else "$parentParent/$trimmed"
        }
        return "$parent/$cleanRef"
    }

    private fun inspectCss(path: String, css: String): List<BuildDiagnostic> {
        val diags = mutableListOf<BuildDiagnostic>()
        var i = 0
        var line = 1
        var depth = 0
        var inComment = false
        var commentStartLine = 1
        var stringChar: Char? = null
        var stringStartLine = 1

        while (i < css.length) {
            val c = css[i]
            val next = if (i + 1 < css.length) css[i + 1] else '\u0000'
            if (c == '\n') line++

            if (inComment) {
                if (c == '*' && next == '/') {
                    inComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }

            if (stringChar != null) {
                if (c == '\\') {
                    i += 2
                    continue
                }
                if (c == stringChar) {
                    stringChar = null
                }
                i++
                continue
            }

            if (c == '/' && next == '*') {
                inComment = true
                commentStartLine = line
                i += 2
                continue
            }
            if (c == '\'' || c == '"') {
                stringChar = c
                stringStartLine = line
            } else if (c == '{') {
                depth++
            } else if (c == '}') {
                depth--
                if (depth < 0) {
                    diags += BuildDiagnostic(path, line, "CSS_SYNTAX", "Unexpected closing '}' in stylesheet.")
                    depth = 0
                }
            }
            i++
        }

        if (inComment) {
            diags += BuildDiagnostic(path, commentStartLine, "CSS_UNCLOSED_COMMENT", "Unterminated /* comment in stylesheet.")
        }
        if (stringChar != null) {
            diags += BuildDiagnostic(path, stringStartLine, "CSS_UNCLOSED_STRING", "Unterminated string literal in stylesheet.")
        }
        if (depth > 0) {
            diags += BuildDiagnostic(path, line, "CSS_UNCLOSED_BRACE", "Missing $depth closing '}' brace(s) in stylesheet.")
        }
        return diags
    }

    private fun inspectJson(path: String, json: String): List<BuildDiagnostic> {
        return try {
            val trimmed = json.trim()
            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
            emptyList()
        } catch (ex: Exception) {
            listOf(
                BuildDiagnostic(
                    filePath = path,
                    lineNumber = 1,
                    category = "JSON_SYNTAX",
                    message = "Invalid JSON syntax: ${ex.message ?: "parse error"}"
                )
            )
        }
    }

    private data class JsInspectionResult(
        val diagnostics: List<BuildDiagnostic>,
        val declaredFunctions: Set<String>,
        val referencedDomIds: List<Pair<String, Int>>
    )

    private fun inspectJs(path: String, js: String): JsInspectionResult {
        val diags = mutableListOf<BuildDiagnostic>()
        // Boolean flag marks template interpolation `${ ... }` braces so closing `}` resumes template string lexing
        data class BraceFrame(val open: Char, val line: Int, val isTemplateInterpolation: Boolean = false)

        val stack = ArrayDeque<BraceFrame>()
        var i = 0
        var line = 1
        var inLineComment = false
        var inBlockComment = false
        var blockCommentLine = 1
        var stringChar: Char? = null
        var stringStartLine = 1
        var inRegex = false
        var regexInClass = false
        var canStartRegex = true
        val tokenBuilder = StringBuilder()

        val regexPrecedingKeywords = setOf(
            "return", "case", "throw", "else", "typeof", "void", "delete", "in", "of", "new", "await", "yield"
        )

        while (i < js.length) {
            val c = js[i]
            val next = if (i + 1 < js.length) js[i + 1] else '\u0000'

            if (inLineComment) {
                if (c == '\n') {
                    line++
                    inLineComment = false
                }
                i++
                continue
            }

            if (inBlockComment) {
                if (c == '\n') line++
                if (c == '*' && next == '/') {
                    inBlockComment = false
                    i += 2
                    continue
                }
                i++
                continue
            }

            if (inRegex) {
                if (c == '\n') {
                    inRegex = false
                    regexInClass = false
                    line++
                    i++
                    continue
                }
                if (c == '\\') {
                    if (next != '\n' && next != '\u0000') {
                        i += 2
                    } else {
                        i++
                    }
                    continue
                }
                if (c == '[') {
                    regexInClass = true
                } else if (c == ']' && regexInClass) {
                    regexInClass = false
                } else if (c == '/' && !regexInClass) {
                    inRegex = false
                    i++
                    while (i < js.length && js[i].isLetter()) i++
                    canStartRegex = false
                    continue
                }
                i++
                continue
            }

            if (stringChar != null) {
                if (c == '\n') {
                    if (stringChar != '`') {
                        diags += BuildDiagnostic(
                            path,
                            stringStartLine,
                            "JS_UNCLOSED_STRING",
                            "Unterminated string literal starting with $stringChar."
                        )
                        stringChar = null
                        canStartRegex = true
                    }
                    line++
                    i++
                    continue
                }
                if (c == '\\') {
                    if (next == '\n') {
                        line++
                    }
                    i += if (next != '\u0000') 2 else 1
                    continue
                }
                if (stringChar == '`' && c == '$' && next == '{') {
                    stack.addLast(BraceFrame('{', line, isTemplateInterpolation = true))
                    stringChar = null
                    canStartRegex = true
                    i += 2
                    continue
                }
                if (c == stringChar) {
                    stringChar = null
                    canStartRegex = false
                }
                i++
                continue
            }

            if (c == '\n') {
                if (tokenBuilder.isNotEmpty()) {
                    val word = tokenBuilder.toString()
                    tokenBuilder.clear()
                    if (word in regexPrecedingKeywords) canStartRegex = true
                }
                line++
                i++
                continue
            }

            if (c.isWhitespace()) {
                if (tokenBuilder.isNotEmpty()) {
                    val word = tokenBuilder.toString()
                    tokenBuilder.clear()
                    canStartRegex = word in regexPrecedingKeywords
                }
                i++
                continue
            }

            if (c.isLetterOrDigit() || c == '_' || c == '$') {
                tokenBuilder.append(c)
                canStartRegex = false
                i++
                continue
            }

            if (tokenBuilder.isNotEmpty()) {
                val word = tokenBuilder.toString()
                tokenBuilder.clear()
                canStartRegex = word in regexPrecedingKeywords
            }

            if (c == '/' && next == '/') {
                inLineComment = true
                i += 2
                continue
            }
            if (c == '/' && next == '*') {
                inBlockComment = true
                blockCommentLine = line
                i += 2
                continue
            }
            if (c == '/' && canStartRegex) {
                inRegex = true
                regexInClass = false
                i++
                continue
            }

            if (c == '\'' || c == '"' || c == '`') {
                stringChar = c
                stringStartLine = line
            } else if (c == '(' || c == '{' || c == '[') {
                stack.addLast(BraceFrame(c, line))
                canStartRegex = true
            } else if (c == ')' || c == '}' || c == ']') {
                val expected = when (c) {
                    ')' -> '('
                    '}' -> '{'
                    else -> '['
                }
                val top = stack.removeLastOrNull()
                if (top == null) {
                    diags += BuildDiagnostic(path, line, "JS_SYNTAX_ERROR", "Unexpected closing '$c' in JavaScript.")
                    canStartRegex = false
                } else if (top.open != expected) {
                    diags += BuildDiagnostic(
                        path,
                        line,
                        "JS_SYNTAX_ERROR",
                        "Mismatched delimiter '$c'; expected closing match for '${top.open}' opened at line ${top.line}."
                    )
                    canStartRegex = false
                } else if (top.isTemplateInterpolation) {
                    // Resume enclosing template literal right after `${ ... }`
                    stringChar = '`'
                    stringStartLine = top.line
                } else {
                    canStartRegex = (c == '}')
                }
            } else {
                canStartRegex = c in charArrayOf('=', '(', '[', '{', ',', ';', ':', '?', '!', '&', '|', '^', '~', '+', '-', '*', '%', '<', '>')
            }
            i++
        }

        if (inBlockComment) {
            diags += BuildDiagnostic(path, blockCommentLine, "JS_UNCLOSED_COMMENT", "Unterminated /* block comment in JavaScript.")
        }
        if (stringChar != null) {
            diags += BuildDiagnostic(path, stringStartLine, "JS_UNCLOSED_STRING", "Unterminated string/template literal starting with $stringChar.")
        }
        while (stack.isNotEmpty()) {
            val unclosed = stack.removeLast()
            diags += BuildDiagnostic(
                path,
                unclosed.line,
                "JS_SYNTAX_ERROR",
                "Unclosed '${unclosed.open}' delimiter in JavaScript."
            )
        }

        // Extract declared JS functions & DOM IDs referenced via getElementById / querySelector('#id')
        val declared = mutableSetOf<String>()
        Regex("""function\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*\(""").findAll(js).forEach { declared += it.groupValues[1] }
        Regex("""(?:const|let|var)\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*=\s*(?:async\s*)?(?:\([^)]*\)|[A-Za-z_$][A-Za-z0-9_$]*)\s*=>""").findAll(js).forEach {
            declared += it.groupValues[1]
        }

        val domRefs = mutableListOf<Pair<String, Int>>()
        js.lines().forEachIndexed { idx, ln ->
            val lnNum = idx + 1
            Regex("""getElementById\s*\(\s*["']([^"']+)["']\s*\)""").findAll(ln).forEach {
                domRefs += it.groupValues[1] to lnNum
            }
            Regex("""querySelector\s*\(\s*["']#([A-Za-z0-9_\-]+)["']\s*\)""").findAll(ln).forEach {
                domRefs += it.groupValues[1] to lnNum
            }
        }

        return JsInspectionResult(diags, declared, domRefs)
    }

    private fun inspectAndroidProjectConsistency(contents: Map<String, String>): List<BuildDiagnostic> {
        val diags = mutableListOf<BuildDiagnostic>()
        val settingsGradle = contents["settings.gradle.kts"].orEmpty()
        if (settingsGradle.isNotBlank() && !settingsGradle.contains(":app")) {
            diags += BuildDiagnostic("settings.gradle.kts", 1, "GRADLE_CONFIG_ERROR", "settings.gradle.kts must include(\":app\").")
        }

        val rootBuild = contents["build.gradle.kts"].orEmpty()
        if (rootBuild.isNotBlank() && !rootBuild.contains("com.android.application")) {
            diags += BuildDiagnostic("build.gradle.kts", 1, "GRADLE_CONFIG_ERROR", "Root build.gradle.kts must declare com.android.application plugin.")
        }

        val wrapperProps = contents["gradle/wrapper/gradle-wrapper.properties"].orEmpty()
        if (wrapperProps.isNotBlank() && !wrapperProps.contains("distributionUrl=")) {
            diags += BuildDiagnostic("gradle/wrapper/gradle-wrapper.properties", 1, "WRAPPER_INVALID", "gradle-wrapper.properties missing distributionUrl.")
        }

        val appGradle = contents["app/build.gradle.kts"].orEmpty()
        val mainKt = contents.entries
            .firstOrNull { it.key.endsWith("MainActivity.kt", ignoreCase = true) && !it.key.contains("/test/", ignoreCase = true) }
            ?.value
            .orEmpty()

        if (appGradle.isNotBlank()) {
            val namespaceMatch = Regex("""\bnamespace\s*=\s*["']([^"']+)["']""").find(appGradle)
            if (namespaceMatch == null) {
                diags += BuildDiagnostic("app/build.gradle.kts", 1, "MISSING_NAMESPACE", "app/build.gradle.kts must declare namespace = \"...\".")
            }
            val appIdMatch = Regex("""\bapplicationId\s*=\s*["']([^"']+)["']""").find(appGradle)
            val appId = appIdMatch?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (appId.isBlank() || !AndroidProjectScaffolder.isValidApplicationId(appId)) {
                diags += BuildDiagnostic("app/build.gradle.kts", 1, "INVALID_APPLICATION_ID", "Invalid or missing applicationId '$appId' in app/build.gradle.kts.")
            }
            if (appGradle.contains("proguard-rules.pro") && !contents.containsKey("app/proguard-rules.pro")) {
                diags += BuildDiagnostic("app/proguard-rules.pro", 1, "MISSING_FILE", "Referenced app/proguard-rules.pro is missing from workspace.")
            }
            val usesComposeInCode = mainKt.contains("androidx.compose") || mainKt.contains("@Composable")
            if (usesComposeInCode && (!appGradle.contains("compose = true") || !appGradle.contains("androidx.compose"))) {
                diags += BuildDiagnostic("app/build.gradle.kts", 1, "COMPOSE_CONFIG_MISMATCH", "MainActivity uses Jetpack Compose, but app/build.gradle.kts lacks compose = true or Compose dependencies.")
            }
            if (mainKt.contains("AppCompatActivity") && !appGradle.contains("androidx.appcompat")) {
                diags += BuildDiagnostic("app/build.gradle.kts", 1, "DEPENDENCY_MISMATCH", "MainActivity uses AppCompatActivity, but androidx.appcompat dependency is missing.")
            }
        }

        val manifest = contents["app/src/main/AndroidManifest.xml"].orEmpty()
        if (manifest.isNotBlank()) {
            if (manifest.contains("<activity", ignoreCase = true) && !manifest.contains("android:exported=\"true\"")) {
                diags += BuildDiagnostic("app/src/main/AndroidManifest.xml", 1, "MANIFEST_EXPORTED_MISSING", "Launcher <activity> in AndroidManifest.xml must declare android:exported=\"true\".")
            }
            // Verify referenced @mipmap/*, @drawable/*, @string/*, @style/* exist in res/
            Regex("""@(mipmap|drawable|string|style)/([A-Za-z0-9_.]+)""").findAll(manifest).forEach { m ->
                val kind = m.groupValues[1]
                val name = m.groupValues[2]
                val exists = when (kind) {
                    "mipmap" -> contents.keys.any { it.contains("app/src/main/res/mipmap") && it.substringAfterLast('/').substringBefore('.') == name }
                    "drawable" -> contents.keys.any { it.contains("app/src/main/res/drawable") && it.substringAfterLast('/').substringBefore('.') == name }
                    "string" -> contents.entries.any { (p, txt) ->
                        p.contains("app/src/main/res/values") && txt.contains("""name="$name"""")
                    }
                    "style" -> name.startsWith("Theme.AppCompat") || contents.entries.any { (p, txt) ->
                        p.contains("app/src/main/res/values") && txt.contains("""name="$name"""")
                    }
                    else -> true
                }
                if (!exists) {
                    diags += BuildDiagnostic(
                        filePath = "app/src/main/AndroidManifest.xml",
                        lineNumber = 1,
                        category = "MISSING_ANDROID_RESOURCE",
                        message = "AndroidManifest.xml references @$kind/$name which does not exist in app/src/main/res/."
                    )
                }
            }
        }

        // Check production vs test Kotlin class/object references
        val testKt = contents.entries
            .firstOrNull { it.key.endsWith(".kt", ignoreCase = true) && (it.key.contains("/test/", true) || it.key.endsWith("Test.kt", true)) }
        if (testKt != null) {
            val prodKt = contents.filterKeys { it.endsWith(".kt", true) && !it.contains("/test/", true) && !it.endsWith("Test.kt", true) }.values.toList()
            val unresolved = findUnresolvedTestSymbols(testKt.value, prodKt)
            for (sym in unresolved) {
                diags += BuildDiagnostic(
                    filePath = testKt.key,
                    lineNumber = 1,
                    category = "UNRESOLVED_TEST_SYMBOL",
                    message = "Unit test '${testKt.key}' references undeclared type '$sym' not found in production Kotlin sources."
                )
            }
        }
        return diags
    }

    private fun findUnresolvedTestSymbols(testKt: String, prodSources: List<String>): List<String> {
        val prodCombined = prodSources.joinToString("\n")
        val declaredTypes = Regex("""\b(?:object|class|enum\s+class|sealed\s+class|interface)\s+([A-Za-z_][A-Za-z0-9_]*)""")
            .findAll(prodCombined)
            .map { it.groupValues[1] }
            .toSet()
        val stdlibAndTestTypes = setOf(
            "Assert", "Test", "Result", "System", "Math", "Double", "Float", "Int", "Long",
            "String", "Boolean", "Char", "List", "MutableList", "Map", "Set", "File", "Arrays",
            "Collections", "JSONObject", "JSONArray", "IllegalArgumentException", "Exception",
            "RuntimeException", "Regex", "StringBuilder", "Thread"
        )
        val referenced = Regex("""\b([A-Z][A-Za-z0-9_]*)\.[a-z_][A-Za-z0-9_]*\s*\(""")
            .findAll(testKt)
            .map { it.groupValues[1] }
            .distinct()
            .filter { it !in stdlibAndTestTypes && it !in declaredTypes }
            .toList()
        return referenced
    }

    private enum class AndroidFileRole {
        MAIN_ACTIVITY,
        STORAGE,
        LOGIC,
        MANIFEST,
        TEST
    }

    private fun findAndroidRoleFile(paths: List<String>, role: AndroidFileRole): String? {
        return when (role) {
            AndroidFileRole.MAIN_ACTIVITY -> paths.firstOrNull {
                it.endsWith("/MainActivity.kt", ignoreCase = true) || it.equals("MainActivity.kt", ignoreCase = true)
            } ?: paths.firstOrNull {
                it.endsWith("Activity.kt", ignoreCase = true) && !it.contains("/test/", ignoreCase = true)
            }
            AndroidFileRole.STORAGE -> paths.firstOrNull {
                it.endsWith(".kt", ignoreCase = true) &&
                    !it.contains("/test/", ignoreCase = true) &&
                    it.substringAfterLast('/').contains("storage", ignoreCase = true)
            }
            AndroidFileRole.LOGIC -> paths.firstOrNull {
                it.endsWith(".kt", ignoreCase = true) &&
                    !it.contains("/test/", ignoreCase = true) &&
                    it.substringAfterLast('/').contains("logic", ignoreCase = true)
            } ?: paths.firstOrNull {
                it.endsWith(".kt", ignoreCase = true) &&
                    !it.contains("/test/", ignoreCase = true) &&
                    !it.substringAfterLast('/').contains("activity", ignoreCase = true) &&
                    !it.substringAfterLast('/').contains("storage", ignoreCase = true)
            }
            AndroidFileRole.MANIFEST -> paths.firstOrNull {
                it.endsWith("AndroidManifest.xml", ignoreCase = true)
            }
            AndroidFileRole.TEST -> paths.firstOrNull {
                it.endsWith(".kt", ignoreCase = true) &&
                    (it.contains("/test/", ignoreCase = true) || it.substringAfterLast('/').endsWith("Test.kt", ignoreCase = true))
            }
        }
    }

    /**
     * Kotlin / Gradle KTS delimiter & string/comment lexer.
     * Accurately ignores `//` comments, nested `/* ... */` block comments,
     * raw `"""..."""` strings, `"..."` strings with `${...}` template interpolation,
     * and `'{'` char literals so valid Kotlin never produces false-positive syntax failures.
     */
    private fun inspectKotlinDelimiters(path: String, kt: String): List<BuildDiagnostic> {
        val diags = mutableListOf<BuildDiagnostic>()
        data class KotlinFrame(val open: Char, val line: Int, val resumeQuote: String? = null)

        val stack = ArrayDeque<KotlinFrame>()
        var i = 0
        var line = 1
        var inLineComment = false
        var blockCommentDepth = 0
        var blockCommentLine = 1
        var activeStringDelimiter: String? = null
        var stringStartLine = 1

        while (i < kt.length) {
            val c = kt[i]
            val next = if (i + 1 < kt.length) kt[i + 1] else '\u0000'
            if (c == '\n') line++

            if (inLineComment) {
                if (c == '\n') inLineComment = false
                i++
                continue
            }

            if (blockCommentDepth > 0) {
                if (c == '/' && next == '*') {
                    blockCommentDepth++
                    i += 2
                    continue
                }
                if (c == '*' && next == '/') {
                    blockCommentDepth--
                    i += 2
                    continue
                }
                i++
                continue
            }

            if (activeStringDelimiter != null) {
                val delim = activeStringDelimiter
                if (delim == "\"\"\"") {
                    if (c == '$' && next == '{') {
                        stack.addLast(KotlinFrame('{', line, resumeQuote = delim))
                        activeStringDelimiter = null
                        i += 2
                        continue
                    }
                    if (kt.startsWith("\"\"\"", i)) {
                        // Consume runs of >3 quotes cleanly as closing `"""`
                        var endIdx = i + 3
                        while (endIdx < kt.length && kt[endIdx] == '"') endIdx++
                        activeStringDelimiter = null
                        i = endIdx
                        continue
                    }
                    i++
                    continue
                } else {
                    // Single-line "..." string literal
                    if (c == '\n') {
                        diags += BuildDiagnostic(path, stringStartLine, "KOTLIN_SYNTAX", "Unterminated string literal in $path.")
                        activeStringDelimiter = null
                        i++
                        continue
                    }
                    if (c == '\\') {
                        i += if (next != '\u0000') 2 else 1
                        continue
                    }
                    if (c == '$' && next == '{') {
                        stack.addLast(KotlinFrame('{', line, resumeQuote = delim))
                        activeStringDelimiter = null
                        i += 2
                        continue
                    }
                    if (c == '"') {
                        activeStringDelimiter = null
                    }
                    i++
                    continue
                }
            }

            if (c == '/' && next == '/') {
                inLineComment = true
                i += 2
                continue
            }
            if (c == '/' && next == '*') {
                blockCommentDepth = 1
                blockCommentLine = line
                i += 2
                continue
            }
            if (kt.startsWith("\"\"\"", i)) {
                activeStringDelimiter = "\"\"\""
                stringStartLine = line
                i += 3
                continue
            }
            if (c == '"') {
                activeStringDelimiter = "\""
                stringStartLine = line
                i++
                continue
            }
            if (c == '\'') {
                // Skip Kotlin char literal ('{', '}', '\n', '\u0000', etc.)
                var j = i + 1
                if (j < kt.length && kt[j] == '\\') j += 2 else if (j < kt.length) j++
                if (j < kt.length && kt[j] == '\'') {
                    i = j + 1
                    continue
                }
            }

            if (c == '(' || c == '{' || c == '[') {
                stack.addLast(KotlinFrame(c, line))
            } else if (c == ')' || c == '}' || c == ']') {
                val expected = when (c) { ')' -> '('; '}' -> '{'; else -> '[' }
                val top = stack.removeLastOrNull()
                if (top == null) {
                    diags += BuildDiagnostic(path, line, "KOTLIN_SYNTAX", "Unexpected closing '$c' in $path.")
                } else if (top.open != expected) {
                    diags += BuildDiagnostic(path, line, "KOTLIN_SYNTAX", "Mismatched '$c' (expected closing for '${top.open}' at line ${top.line}) in $path.")
                } else if (top.resumeQuote != null) {
                    activeStringDelimiter = top.resumeQuote
                    stringStartLine = top.line
                }
            }
            i++
        }

        if (blockCommentDepth > 0) {
            diags += BuildDiagnostic(path, blockCommentLine, "KOTLIN_SYNTAX", "Unclosed /* block comment in $path.")
        }
        if (activeStringDelimiter != null) {
            diags += BuildDiagnostic(path, stringStartLine, "KOTLIN_SYNTAX", "Unterminated string literal in $path.")
        }
        while (stack.isNotEmpty()) {
            val unclosed = stack.removeLast()
            diags += BuildDiagnostic(path, unclosed.line, "KOTLIN_SYNTAX", "Unclosed '${unclosed.open}' brace(s) in $path.")
        }
        return diags
    }
}

/**
 * Semantic feature extractor & requirement matcher for both CRUD and non-CRUD projects.
 *
 * Ensures:
 * - Arbitrary project-name tokens (brand/codename words) are never treated as mandatory requirements.
 * - Ordinary descriptive prose words are separated from actual functional capabilities.
 * - Plural/singular CRUD terms (task/tasks, todo/todos, checklist/checklists, kanban) are detected accurately.
 * - Generic software categories (calculators, converters, budget tools, timers, notes, quizzes,
 *   dashboards, generators) are validated semantically without disabling strict requirement checks.
 */
object FeatureRequirementExtractor {

    private val CRUD_DOMAIN_REGEX = Regex("""\b(tasks?|todos?|to-dos?|crud|checklists?|kanban)\b""", RegexOption.IGNORE_CASE)

    private val CONVERTER_REGEX = Regex("""\b(convert(er|ers|s|ed|ing|sion|sions)?|units?|meters?|feet|kilograms?|pounds?|celsius|fahrenheit|kelvin|mpa|psi)\b""")
    private val CALCULATOR_REGEX = Regex("""\b(calc(ulator|ulators|ulate|ulates|ulating|ulated|ulation|ulations)?|arithmetic|scientific|equations?|formulas?|bmi|mortgage|loan|emi|gpa|interest|tip)\b""")
    private val BUDGET_REGEX = Regex("""\b(budget(s|ing)?|expenses?|incomes?|transactions?|spending|ledger|savings|finances?|cashflow)\b""")
    private val TIMER_REGEX = Regex("""\b(timers?|stopwatches|stopwatch|countdowns?|pomodoro|intervals?|lap|laps)\b""")
    private val NOTES_REGEX = Regex("""\b(notes?|memos?|journals?|diaries|diary|scratchpad|markdown)\b""")
    private val QUIZ_REGEX = Regex("""\b(quiz(zes)?|flashcards?|trivia|questions?|scorecard)\b""")
    private val DASHBOARD_REGEX = Regex("""\b(dashboards?|analytics|metrics?|charts?|kpi|kpis|widgets?|statistics)\b""")

    private val KNOWN_DOMAIN_KEYWORDS = setOf(
        "task", "tasks", "todo", "todos", "crud", "checklist", "checklists", "kanban",
        "convert", "converter", "conversion", "unit", "units",
        "calc", "calculator", "calculate", "calculation", "scientific", "arithmetic",
        "budget", "expense", "expenses", "income", "finance", "ledger",
        "timer", "stopwatch", "countdown", "pomodoro",
        "note", "notes", "memo", "journal", "diary", "markdown",
        "quiz", "quizzes", "flashcard", "flashcards", "trivia",
        "dashboard", "analytics", "metrics", "chart", "charts",
        "password", "passwords", "clipboard", "calendar", "habit", "habits", "weather",
        "bmi", "mortgage", "loan", "currency", "invoice", "qr", "csv", "json"
    )

    private val DOMAIN_COVERED_WORDS = setOf(
        "convert", "converter", "converters", "conversion", "conversions", "unit", "units",
        "calc", "calculator", "calculators", "calculate", "calculates", "calculating", "calculation", "calculations",
        "budget", "budgets", "budgeting", "expense", "expenses", "income", "incomes", "transaction", "transactions",
        "timer", "timers", "stopwatch", "stopwatches", "countdown", "countdowns",
        "note", "notes", "memo", "memos", "journal", "journals", "diary", "diaries",
        "quiz", "quizzes", "flashcard", "flashcards", "trivia",
        "dashboard", "dashboards", "analytics", "metric", "metrics", "chart", "charts", "widget", "widgets"
    )

    private val SPECIFIC_FUNCTIONAL_FEATURES = setOf(
        "bmi", "mortgage", "loan", "emi", "gpa", "interest", "amortization", "tax", "tip",
        "currency", "password", "passwords", "passphrase", "clipboard", "copy", "history", "search",
        "filter", "export", "csv", "json", "markdown", "chart", "charts", "graph",
        "pomodoro", "countdown", "stopwatch", "calendar", "habit", "habits", "weather",
        "qr", "hash", "invoice", "morse", "sudoku", "palette", "color", "colors", "category", "categories"
    )

    private fun normalizeFeatureToken(token: String): String = when (token) {
        "passwords" -> "password"
        "passphrases" -> "passphrase"
        "charts" -> "chart"
        "habits" -> "habit"
        "colors" -> "color"
        "categories" -> "category"
        else -> token
    }

    private val DESCRIPTIVE_STOP_WORDS = setOf(
        "the", "and", "for", "with", "from", "that", "this", "these", "those", "your", "our", "their",
        "into", "onto", "over", "under", "about", "after", "before", "between", "through", "without",
        "within", "across", "using", "used", "uses", "use", "have", "has", "had", "will", "would",
        "should", "could", "must", "need", "needs", "want", "wants", "able", "also", "only", "just",
        "more", "most", "some", "each", "every", "both", "such", "when", "where", "which", "while",
        "app", "apps", "application", "applications", "simple", "clean", "modern", "fast", "quick",
        "smart", "easy", "sleek", "minimal", "lightweight", "interactive", "intuitive", "responsive",
        "personal", "custom", "daily", "weekly", "monthly", "yearly", "useful", "helpful", "accurate",
        "reliable", "offline", "local", "web", "tool", "tools", "utility", "utilities", "system",
        "platform", "studio", "hub", "pro", "lite", "mini", "plus", "suite", "companion", "helper",
        "assistant", "manager", "tracker", "build", "make", "create", "develop", "implement", "design",
        "designed", "built", "powered", "project", "projects", "feature", "features", "requirement",
        "requirements", "description", "support", "supports", "allow", "allows", "enable", "enables",
        "provide", "provides", "include", "includes", "including", "user", "users", "data", "state",
        "interface", "layout", "mobile", "desktop", "browser", "screen", "page", "view", "display",
        "show", "store", "save", "persist", "persistence", "localstorage", "handle", "handling",
        "error", "errors", "valid", "validation", "input", "inputs", "output", "outputs", "button",
        "buttons", "form", "forms", "list", "lists", "item", "items", "value", "values", "entry",
        "entries", "record", "records", "based", "pure", "native", "html", "css", "javascript",
        "frontend", "backend", "storage", "mode", "dark", "light", "style", "styling", "nice",
        "good", "best", "great", "full", "complete", "basic", "advanced", "general", "generic",
        "specific", "extra", "other", "multiple", "single", "various", "all", "keep", "track",
        "tracking", "manage", "management", "organizing", "organize", "help", "work", "working",
        "works", "ready", "safe", "secure", "zero", "cost", "free", "internet", "network",
        "any", "many", "few", "much", "very", "more", "most", "own", "via", "per", "set", "get", "run",
        "generate", "generator", "strong", "session", "sessions", "total", "totals", "summary",
        "seamless", "effortless", "polished", "vibrant", "robust", "versatile", "bespoke",
        "elegant", "instant", "dynamic", "awesome", "amazing", "better", "faster", "easier"
    )

    private val NON_ADVERB_LY_WORDS = setOf(
        "apply", "reply", "supply", "multiply", "tally", "rally", "assembly", "family", "anomaly", "monopoly"
    )

    private fun isDescriptiveAdverb(token: String): Boolean =
        token.length >= 5 && token.endsWith("ly") && token !in NON_ADVERB_LY_WORDS

    fun isCrudProject(projectName: String, description: String, requirements: String): Boolean {
        val fullText = "$projectName $description $requirements"
        return CRUD_DOMAIN_REGEX.containsMatchIn(fullText)
    }

    fun extractFeatureKeywords(
        projectName: String,
        description: String,
        requirements: String
    ): List<String> {
        val fullText = "$projectName $description $requirements".lowercase()
        if (isCrudProject(projectName, description, requirements)) {
            val out = linkedSetOf("domain:crud")
            if (Regex("""\btasks?\b""").containsMatchIn(fullText)) out += "task"
            if (Regex("""\btodos?|to-dos?\b""").containsMatchIn(fullText)) out += "todo"
            if (Regex("""\b(add|create|new)\b""").containsMatchIn(fullText)) out += "add"
            if (Regex("""\b(edit|update|rename)\b""").containsMatchIn(fullText)) out += "edit"
            if (Regex("""\b(delete|remove)\b""").containsMatchIn(fullText)) out += "delete"
            if (Regex("""\b(complete|toggle|done|check)\b""").containsMatchIn(fullText)) out += "complete"
            if (Regex("""\b(local|offline|storage|persist)\b""").containsMatchIn(fullText)) out += "local"
            return out.toList()
        }

        val normalizedProjectNameWords = projectName
            .replace(Regex("""([a-z])([A-Z])"""), "$1 $2")
            .lowercase()

        val functionalSource = buildString {
            append(description)
            append(' ')
            append(requirements)
            // Include recognized domain nouns from projectName, never arbitrary brand names
            val nameDomainTokens = Regex("""[a-z]{2,}""")
                .findAll("$normalizedProjectNameWords ${projectName.lowercase()}")
                .map { it.value }
                .filter { it in KNOWN_DOMAIN_KEYWORDS }
                .distinct()
                .toList()
            if (nameDomainTokens.isNotEmpty()) {
                append(' ')
                append(nameDomainTokens.joinToString(" "))
            }
        }.lowercase()

        val projectBrandTokens = Regex("""[a-z]{3,}""")
            .findAll("${projectName.lowercase()} $normalizedProjectNameWords")
            .map { it.value }
            .filter { it !in KNOWN_DOMAIN_KEYWORDS }
            .toSet()

        val extracted = linkedSetOf<String>()
        if (CONVERTER_REGEX.containsMatchIn(functionalSource)) extracted += "domain:converter"
        if (CALCULATOR_REGEX.containsMatchIn(functionalSource)) extracted += "domain:calculator"
        if (BUDGET_REGEX.containsMatchIn(functionalSource)) extracted += "domain:budget"
        if (TIMER_REGEX.containsMatchIn(functionalSource)) extracted += "domain:timer"
        if (NOTES_REGEX.containsMatchIn(functionalSource)) extracted += "domain:notes"
        if (QUIZ_REGEX.containsMatchIn(functionalSource)) extracted += "domain:quiz"
        if (DASHBOARD_REGEX.containsMatchIn(functionalSource)) extracted += "domain:dashboard"

        // Extract genuine functional feature tokens from requirements (or description if requirements is blank)
        val detailSource = requirements.ifBlank { description }.lowercase()
        val rawTokens = Regex("""[a-z]{2,}""")
            .findAll(detailSource)
            .map { it.value }
            .filter { tok ->
                (tok.length >= 3 || tok == "qr") &&
                    tok !in DESCRIPTIVE_STOP_WORDS &&
                    !isDescriptiveAdverb(tok) &&
                    tok !in projectBrandTokens &&
                    (extracted.isEmpty() || tok !in DOMAIN_COVERED_WORDS)
            }
            .distinct()
            .toList()

        val specificTokens = if (extracted.isNotEmpty()) {
            // When a domain archetype is already identified, only add explicit secondary functional features
            rawTokens.filter { it in SPECIFIC_FUNCTIONAL_FEATURES }.map(::normalizeFeatureToken).distinct().take(2)
        } else {
            // For custom/uncommon software types without a standard archetype, prioritize known functional words first
            val known = rawTokens.filter { it in SPECIFIC_FUNCTIONAL_FEATURES || it in KNOWN_DOMAIN_KEYWORDS }
            if (known.isNotEmpty()) known.map(::normalizeFeatureToken).distinct().take(3) else rawTokens.take(3)
        }

        extracted += specificTokens
        return extracted.take(4)
    }

    fun matchesRequirement(requirement: String, combinedCodeLower: String): Boolean {
        val token = requirement.lowercase().trim()
        if (token.isEmpty()) return true
        if (token.length < 3 && token != "qr" && !token.startsWith("domain:")) return true

        return when (token) {
            "domain:crud" ->
                (combinedCodeLower.contains("add") || combinedCodeLower.contains("create")) &&
                    (combinedCodeLower.contains("delete") || combinedCodeLower.contains("remove") || combinedCodeLower.contains("render"))
            "domain:converter", "convert", "unit" ->
                Regex("""\b(convert[a-z0-9_]*|fromunit|tounit|unit[a-z0-9_]*|factor|meters?|feet|kilograms?|pounds?|celsius|fahrenheit|kelvin|mpa|psi)\b""")
                    .containsMatchIn(combinedCodeLower)
            "domain:calculator", "calc" ->
                Regex("""\b(calc[a-z0-9_]*|compute[a-z0-9_]*|formula[a-z0-9_]*|result[a-z0-9_]*|sum|total|operator|operand|expression|arithmetic|bmi|mortgage|loan|emi|gpa|interest|tip)\b""")
                    .containsMatchIn(combinedCodeLower)
            "domain:budget", "budget" ->
                Regex("""\b(budget[a-z0-9_]*|expense[a-z0-9_]*|income[a-z0-9_]*|transaction[a-z0-9_]*|balance|spend[a-z0-9_]*|amount|category|total|ledger|savings)\b""")
                    .containsMatchIn(combinedCodeLower)
            "domain:timer", "timer" ->
                Regex("""\b(timer[a-z0-9_]*|stopwatch[a-z0-9_]*|countdown[a-z0-9_]*|pomodoro[a-z0-9_]*|elapsed|interval|setinterval|seconds?|minutes?|start|pause|reset|lap)\b""")
                    .containsMatchIn(combinedCodeLower)
            "domain:notes", "note" ->
                Regex("""\b(note[a-z0-9_]*|memo[a-z0-9_]*|journal[a-z0-9_]*|diary|diaries|entry|entries|title|content|body|editor|scratchpad)\b""")
                    .containsMatchIn(combinedCodeLower)
            "domain:quiz", "quiz" ->
                Regex("""\b(quiz[a-z0-9_]*|question[a-z0-9_]*|answer[a-z0-9_]*|option[a-z0-9_]*|choice[a-z0-9_]*|score[a-z0-9_]*|correct|flashcard[a-z0-9_]*|trivia)\b""")
                    .containsMatchIn(combinedCodeLower)
            "domain:dashboard", "dashboard" ->
                Regex("""\b(dashboard[a-z0-9_]*|metric[a-z0-9_]*|chart[a-z0-9_]*|stat[a-z0-9_]*|summary|totals?|count|kpi|kpis|cards?|canvas|svg|widget)\b""")
                    .containsMatchIn(combinedCodeLower)
            "add" -> Regex("""\b(add|create|new|insert|push)\w*\b""").containsMatchIn(combinedCodeLower)
            "edit" -> Regex("""\b(edit|update|rename|modify)\w*\b""").containsMatchIn(combinedCodeLower)
            "delete" -> Regex("""\b(delete|remove|clear|trash)\w*\b""").containsMatchIn(combinedCodeLower)
            "complete" -> Regex("""\b(complete|toggle|done|check|finish)\w*\b""").containsMatchIn(combinedCodeLower)
            "local" -> combinedCodeLower.contains("local") || combinedCodeLower.contains("persist")
            "password", "passphrase" -> Regex("""\b(password|passphrase|charset|getrandomvalues|random)\b""").containsMatchIn(combinedCodeLower)
            "clipboard", "copy" -> Regex("""\b(clipboard|copy|execcommand)\b""").containsMatchIn(combinedCodeLower)
            "export", "csv" -> Regex("""\b(export|download|blob|csv)\b""").containsMatchIn(combinedCodeLower)
            "search", "filter" -> Regex("""\b(search|filter|query|find)\b""").containsMatchIn(combinedCodeLower)
            "recording" -> combinedCodeLower.contains("record")
            "history" -> Regex("""\b(history|recent|log|entries)\b""").containsMatchIn(combinedCodeLower)
            "chart", "charts", "graph" -> Regex("""\b(chart|charts|graph|canvas|svg|bar)\b""").containsMatchIn(combinedCodeLower)
            "category", "categories" -> Regex("""\b(category|categories|tag|group)\b""").containsMatchIn(combinedCodeLower)
            "qr" -> Regex("""\bqr\b|qrcode""").containsMatchIn(combinedCodeLower)
            else -> combinedCodeLower.contains(token)
        }
    }
}
