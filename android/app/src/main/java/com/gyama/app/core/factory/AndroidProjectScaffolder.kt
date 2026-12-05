package com.gyama.app.core.factory

import com.gyama.app.data.local.entity.ProjectEntity

/**
 * Generates and normalizes complete, self-contained Android Studio / Gradle projects
 * for GYAMA's ANDROID_NATIVE_KOTLIN target.
 *
 * Preserves GYAMA's verified zero-cost open-source Android stack:
 * - AGP 8.8.2, Kotlin 2.0.21, Compose plugin 2.0.21, Gradle 8.10.2 wrapper config
 * - compileSdk 35, minSdk 26, targetSdk 35, Java 17
 * - Valid vector adaptive launcher icons, themes.xml, strings.xml, proguard-rules.pro
 * - Explicit runId traceability inside AndroidManifest.xml + BuildConfig
 */
object AndroidProjectScaffolder {

    const val AGP_VERSION = "8.8.2"
    const val KOTLIN_VERSION = "2.0.21"
    const val GRADLE_WRAPPER_DISTRIBUTION = "https\\://services.gradle.org/distributions/gradle-8.10.2-bin.zip"
    const val GRADLE_WRAPPER_SHA256 = "31c55713e40233a8303827ceb42ca48a47267a0ad4bab9177123121e71524c26"

    private val APP_ID_REGEX = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    private val PACKAGE_LINE_REGEX = Regex("""^\s*package\s+([A-Za-z_][A-Za-z0-9_.]*)""", RegexOption.MULTILINE)
    private val RESERVED_JAVA_WORDS = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
        "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
        "interface", "long", "native", "new", "package", "private", "protected", "public",
        "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "in", "is", "as",
        "fun", "val", "var", "object", "when"
    )

    data class ScaffolderOutput(
        val applicationId: String,
        val textFiles: Map<String, String>,
        val binaryFiles: Map<String, ByteArray>
    )

    fun isValidApplicationId(appId: String): Boolean {
        val clean = appId.trim()
        if (!APP_ID_REGEX.matches(clean)) return false
        return clean.split('.').all { seg -> seg !in RESERVED_JAVA_WORDS }
    }

    fun computeApplicationId(projectName: String): String {
        val rawSeg = projectName.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "app" }
        val safeSeg = when {
            rawSeg.first().isDigit() -> "app_$rawSeg"
            rawSeg in RESERVED_JAVA_WORDS -> "${rawSeg}_app"
            else -> rawSeg
        }.take(24).trimEnd('_').ifBlank { "app" }
        return "com.gyama.generated.$safeSeg"
    }

    fun sanitizeGradleProjectName(projectName: String): String =
        projectName.trim()
            .replace(Regex("[^A-Za-z0-9_\\-]"), "_")
            .trim('_')
            .ifBlank { "GyamaGeneratedApp" }
            .take(40)

    fun escapeXml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "\\'")

    fun ensureCompleteAndroidProject(
        project: ProjectEntity,
        runId: String,
        existingTextFiles: Map<String, String>,
        assetLoader: ((String) -> ByteArray?)? = null
    ): ScaffolderOutput {
        val mutable = linkedMapOf<String, String>()
        mutable.putAll(existingTextFiles)

        // Resolve canonical applicationId: preserve consistent AI package if valid, else use project-derived ID
        val ktSources = mutable.filterKeys { it.endsWith(".kt", ignoreCase = true) }
        val detectedMainPkg = ktSources.entries
            .firstOrNull { it.key.endsWith("MainActivity.kt", ignoreCase = true) || !it.key.contains("/test/", ignoreCase = true) }
            ?.value
            ?.let { PACKAGE_LINE_REGEX.find(it)?.groupValues?.getOrNull(1)?.trim() }
            ?.takeIf { isValidApplicationId(it) }
        val applicationId = detectedMainPkg ?: computeApplicationId(project.name)
        val pkgPath = applicationId.replace('.', '/')

        // Unify Kotlin sources & test package declarations so every Kotlin file compiles together cleanly
        val oldPackages = ktSources.values
            .mapNotNull { PACKAGE_LINE_REGEX.find(it)?.groupValues?.getOrNull(1)?.trim() }
            .filter { it.isNotBlank() && it != applicationId }
            .toSet()

        val ktEntries = mutable.entries.filter { it.key.endsWith(".kt", ignoreCase = true) }.toList()
        for ((path, content) in ktEntries) {
            var updated = content
            val curPkg = PACKAGE_LINE_REGEX.find(content)?.groupValues?.getOrNull(1)?.trim()
            if (curPkg != applicationId) {
                updated = if (curPkg != null) {
                    PACKAGE_LINE_REGEX.replaceFirst(updated, "package $applicationId")
                } else {
                    "package $applicationId\n\n$updated"
                }
            }
            for (oldPkg in oldPackages) {
                updated = updated.replace("import $oldPkg.", "import $applicationId.")
            }
            val fileName = path.substringAfterLast('/')
            val normalizedPath = if (path.contains("/test/", ignoreCase = true) || fileName.endsWith("Test.kt", ignoreCase = true)) {
                "app/src/test/java/$pkgPath/$fileName"
            } else {
                "app/src/main/java/$pkgPath/$fileName"
            }
            if (normalizedPath != path) {
                mutable.remove(path)
            }
            mutable[normalizedPath] = updated
        }

        // Inspect Kotlin UI style (Compose vs AppCompat) so app/build.gradle.kts and themes.xml match 100%
        val mainActivityText = mutable.entries
            .firstOrNull { it.key.endsWith("/MainActivity.kt", ignoreCase = true) }
            ?.value
            .orEmpty()
        val usesAppCompat = mainActivityText.contains("AppCompatActivity") ||
            mainActivityText.contains("androidx.appcompat")
        val usesCompose = mainActivityText.contains("androidx.compose") ||
            mainActivityText.contains("setContent {") ||
            mainActivityText.contains("@Composable") ||
            !usesAppCompat

        // Root Gradle files
        mutable["settings.gradle.kts"] = buildSettingsGradleKts(project.name)
        mutable["build.gradle.kts"] = buildRootBuildGradleKts(enableComposePlugin = usesCompose)
        mutable["gradle.properties"] = buildGradleProperties()

        // Gradle Wrapper text + properties + binary JAR
        val gradlewText = assetLoader?.invoke("factory/gradlew")?.toString(Charsets.UTF_8)
            ?.replace("\r\n", "\n")
            ?: fallbackUnixGradlew()
        val gradlewBatText = assetLoader?.invoke("factory/gradlew.bat")?.toString(Charsets.UTF_8)
            ?: fallbackWindowsGradlewBat()
        mutable["gradlew"] = gradlewText
        mutable["gradlew.bat"] = gradlewBatText
        mutable["gradle/wrapper/gradle-wrapper.properties"] = buildGradleWrapperProperties()

        val binaryFiles = linkedMapOf<String, ByteArray>()
        assetLoader?.invoke("factory/gradle-wrapper.jar")?.let { jarBytes ->
            if (jarBytes.isNotEmpty()) {
                binaryFiles["gradle/wrapper/gradle-wrapper.jar"] = jarBytes
            }
        }

        // App module Gradle & ProGuard
        mutable["app/proguard-rules.pro"] = buildProguardRules(applicationId)
        mutable["app/build.gradle.kts"] = buildAppGradleKts(
            applicationId = applicationId,
            runId = runId,
            usesCompose = usesCompose,
            usesAppCompat = usesAppCompat
        )

        // Android Manifest (guaranteed exported=true, no deprecated manifest package/uses-sdk, valid refs, embedded runId)
        val extraPermissions = extractManifestPermissions(mutable["app/src/main/AndroidManifest.xml"].orEmpty())
        mutable["app/src/main/AndroidManifest.xml"] = buildAndroidManifestXml(
            runId = runId,
            usesAppCompat = usesAppCompat,
            permissions = extraPermissions
        )

        // Android Resources (matching all Manifest references cleanly)
        mutable["app/src/main/res/values/strings.xml"] = buildStringsXml(project.name)
        mutable["app/src/main/res/values/themes.xml"] = buildThemesXml(usesAppCompat = usesAppCompat)
        mutable["app/src/main/res/drawable/ic_launcher_background.xml"] = buildLauncherBackgroundXml()
        mutable["app/src/main/res/drawable/ic_launcher_foreground.xml"] = buildLauncherForegroundXml()
        mutable["app/src/main/res/mipmap-anydpi/ic_launcher.xml"] = buildAdaptiveIconXml()
        mutable["app/src/main/res/mipmap-anydpi/ic_launcher_round.xml"] = buildAdaptiveIconXml()

        return ScaffolderOutput(
            applicationId = applicationId,
            textFiles = mutable,
            binaryFiles = binaryFiles
        )
    }

    fun extractKotlinPublicApiSummary(files: Map<String, String>): String {
        val parts = mutableListOf<String>()
        val typeRegex = Regex("""\b(?:object|class|data class|sealed class|enum class)\s+([A-Za-z_][A-Za-z0-9_]*)""")
        val funRegex = Regex("""^\s*(?:override\s+|suspend\s+|private\s+)?fun\s+([A-Za-z_][A-Za-z0-9_]*)\s*\(([^)]*)\)(?:\s*:\s*([^\n{=]+))?""", RegexOption.MULTILINE)
        for ((path, content) in files) {
            if (!path.endsWith(".kt", ignoreCase = true) || path.contains("/test/", ignoreCase = true)) continue
            val shortName = path.substringAfterLast('/').substringBeforeLast('.')
            val types = typeRegex.findAll(content).map { it.groupValues[1] }.distinct().take(6).toList()
            val sigs = funRegex.findAll(content)
                .filter { !it.groupValues[0].trimStart().startsWith("private ") }
                .map { m ->
                    val ret = m.groupValues[3].trim()
                    if (ret.isNotEmpty()) "${m.groupValues[1]}(${m.groupValues[2].trim()}): $ret"
                    else "${m.groupValues[1]}(${m.groupValues[2].trim()})"
                }
                .distinct()
                .take(10)
                .toList()
            if (types.isNotEmpty() || sigs.isNotEmpty()) {
                parts += "- $shortName | Types: ${types.joinToString(", ").ifBlank { "none" }} | Functions: ${sigs.joinToString("; ").ifBlank { "none" }}"
            }
        }
        return parts.joinToString("\n")
    }

    private fun extractManifestPermissions(manifestXml: String): List<String> =
        Regex("""<uses-permission\s+[^>]*android:name\s*=\s*["']([^"']+)["']""")
            .findAll(manifestXml)
            .map { it.groupValues[1].trim() }
            .filter { it.startsWith("android.permission.") }
            .distinct()
            .toList()

    private fun buildSettingsGradleKts(projectName: String): String = """
        pluginManagement {
            repositories {
                google {
                    content {
                        includeGroupByRegex("com\\.android.*")
                        includeGroupByRegex("com\\.google.*")
                        includeGroupByRegex("androidx.*")
                    }
                }
                mavenCentral()
                gradlePluginPortal()
            }
        }

        dependencyResolutionManagement {
            repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
            repositories {
                google()
                mavenCentral()
            }
        }

        rootProject.name = "${sanitizeGradleProjectName(projectName)}"
        include(":app")
    """.trimIndent()

    private fun buildRootBuildGradleKts(enableComposePlugin: Boolean): String = buildString {
        appendLine("plugins {")
        appendLine("""    id("com.android.application") version "$AGP_VERSION" apply false""")
        appendLine("""    id("org.jetbrains.kotlin.android") version "$KOTLIN_VERSION" apply false""")
        if (enableComposePlugin) {
            appendLine("""    id("org.jetbrains.kotlin.plugin.compose") version "$KOTLIN_VERSION" apply false""")
        }
        appendLine("}")
    }.trimEnd()

    private fun buildGradleProperties(): String = """
        org.gradle.jvmargs=-Xmx1280m -XX:MaxMetaspaceSize=384m -Dfile.encoding=UTF-8
        android.useAndroidX=true
        kotlin.code.style=official
        android.nonTransitiveRClass=true
    """.trimIndent()

    private fun buildGradleWrapperProperties(): String = """
        distributionBase=GRADLE_USER_HOME
        distributionPath=wrapper/dists
        distributionUrl=$GRADLE_WRAPPER_DISTRIBUTION
        distributionSha256Sum=$GRADLE_WRAPPER_SHA256
        networkTimeout=10000
        validateDistributionUrl=true
        zipStoreBase=GRADLE_USER_HOME
        zipStorePath=wrapper/dists
    """.trimIndent()

    private fun buildProguardRules(applicationId: String): String = """
        # Keep generated app entry points and domain models
        -keep class $applicationId.** { *; }
    """.trimIndent()

    private fun buildAppGradleKts(
        applicationId: String,
        runId: String,
        usesCompose: Boolean,
        usesAppCompat: Boolean
    ): String {
        val safeRunId = runId.replace("\"", "")
        return buildString {
            appendLine("plugins {")
            appendLine("""    id("com.android.application")""")
            appendLine("""    id("org.jetbrains.kotlin.android")""")
            if (usesCompose) {
                appendLine("""    id("org.jetbrains.kotlin.plugin.compose")""")
            }
            appendLine("}")
            appendLine()
            appendLine("android {")
            appendLine("""    namespace = "$applicationId"""")
            appendLine("    compileSdk = 35")
            appendLine()
            appendLine("    defaultConfig {")
            appendLine("""        applicationId = "$applicationId"""")
            appendLine("        minSdk = 26")
            appendLine("        targetSdk = 35")
            appendLine("        versionCode = 1")
            appendLine("""        versionName = "1.0.0"""")
            appendLine("""        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"""")
            appendLine("""        buildConfigField("String", "GYAMA_RUN_ID", "\"$safeRunId\"")""")
            appendLine("    }")
            appendLine()
            appendLine("    buildTypes {")
            appendLine("        release {")
            appendLine("            isMinifyEnabled = false")
            appendLine("""            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")""")
            appendLine("        }")
            appendLine("    }")
            appendLine()
            appendLine("    compileOptions {")
            appendLine("        sourceCompatibility = JavaVersion.VERSION_17")
            appendLine("        targetCompatibility = JavaVersion.VERSION_17")
            appendLine("    }")
            appendLine()
            appendLine("    buildFeatures {")
            appendLine("        buildConfig = true")
            if (usesCompose) {
                appendLine("        compose = true")
            }
            appendLine("    }")
            appendLine("}")
            appendLine()
            appendLine("kotlin {")
            appendLine("    compilerOptions {")
            appendLine("        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)")
            appendLine("    }")
            appendLine("}")
            appendLine()
            appendLine("dependencies {")
            appendLine("""    implementation("androidx.core:core-ktx:1.16.0")""")
            appendLine("""    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")""")
            if (usesCompose) {
                appendLine("""    implementation("androidx.activity:activity-compose:1.10.1")""")
                appendLine("""    val composeBom = platform("androidx.compose:compose-bom:2025.04.01")""")
                appendLine("    implementation(composeBom)")
                appendLine("""    implementation("androidx.compose.ui:ui")""")
                appendLine("""    implementation("androidx.compose.ui:ui-graphics")""")
                appendLine("""    implementation("androidx.compose.ui:ui-tooling-preview")""")
                appendLine("""    implementation("androidx.compose.material3:material3")""")
            }
            if (usesAppCompat) {
                appendLine("""    implementation("androidx.appcompat:appcompat:1.7.0")""")
                appendLine("""    implementation("com.google.android.material:material:1.12.0")""")
            }
            appendLine("""    testImplementation("junit:junit:4.13.2")""")
            appendLine("}")
        }.trimEnd()
    }

    private fun buildAndroidManifestXml(
        runId: String,
        usesAppCompat: Boolean,
        permissions: List<String>
    ): String {
        val safeRunId = escapeXml(runId)
        val permBlock = permissions.joinToString("\n") { """    <uses-permission android:name="$it" />""" }
        return buildString {
            appendLine("""<?xml version="1.0" encoding="utf-8"?>""")
            appendLine("""<manifest xmlns:android="http://schemas.android.com/apk/res/android">""")
            if (permBlock.isNotBlank()) {
                appendLine(permBlock)
            }
            appendLine("    <application")
            appendLine("""        android:allowBackup="true"""")
            appendLine("""        android:icon="@mipmap/ic_launcher"""")
            appendLine("""        android:roundIcon="@mipmap/ic_launcher_round"""")
            appendLine("""        android:label="@string/app_name"""")
            appendLine("""        android:supportsRtl="true"""")
            appendLine("""        android:theme="@style/Theme.GeneratedApp">""")
            appendLine("""        <meta-data""")
            appendLine("""            android:name="com.gyama.factory.run_id"""")
            appendLine("""            android:value="$safeRunId" />""")
            appendLine("""        <activity""")
            appendLine("""            android:name=".MainActivity"""")
            appendLine("""            android:exported="true"""")
            appendLine("""            android:theme="@style/Theme.GeneratedApp">""")
            appendLine("            <intent-filter>")
            appendLine("""                <action android:name="android.intent.action.MAIN" />""")
            appendLine("""                <category android:name="android.intent.category.LAUNCHER" />""")
            appendLine("            </intent-filter>")
            appendLine("        </activity>")
            appendLine("    </application>")
            appendLine("</manifest>")
        }.trimEnd()
    }

    private fun buildStringsXml(projectName: String): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <resources>
            <string name="app_name">${escapeXml(projectName.trim().ifBlank { "GYAMA App" })}</string>
        </resources>
    """.trimIndent()

    private fun buildThemesXml(usesAppCompat: Boolean): String {
        val parentTheme = if (usesAppCompat) {
            "Theme.Material3.DayNight.NoActionBar"
        } else {
            "android:Theme.Material.NoActionBar"
        }
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <resources>
                <style name="Theme.GeneratedApp" parent="$parentTheme" />
            </resources>
        """.trimIndent()
    }

    private fun buildLauncherBackgroundXml(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <vector xmlns:android="http://schemas.android.com/apk/res/android"
            android:width="108dp"
            android:height="108dp"
            android:viewportWidth="108"
            android:viewportHeight="108">
            <path
                android:fillColor="#0B111E"
                android:pathData="M0,0h108v108h-108z" />
        </vector>
    """.trimIndent()

    private fun buildLauncherForegroundXml(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <vector xmlns:android="http://schemas.android.com/apk/res/android"
            android:width="108dp"
            android:height="108dp"
            android:viewportWidth="108"
            android:viewportHeight="108">
            <path
                android:fillColor="#2563EB"
                android:pathData="M54,22 L82,38 L82,70 L54,86 L26,70 L26,38 Z" />
            <path
                android:fillColor="#E2E8F0"
                android:pathData="M54,36 L70,45 L70,63 L54,72 L38,63 L38,45 Z" />
        </vector>
    """.trimIndent()

    private fun buildAdaptiveIconXml(): String = """
        <?xml version="1.0" encoding="utf-8"?>
        <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
            <background android:drawable="@drawable/ic_launcher_background" />
            <foreground android:drawable="@drawable/ic_launcher_foreground" />
            <monochrome android:drawable="@drawable/ic_launcher_foreground" />
        </adaptive-icon>
    """.trimIndent()

    private fun fallbackUnixGradlew(): String = """
        #!/bin/sh
        APP_HOME=${'$'}(cd "${'$'}(dirname "${'$'}0")" && pwd)
        exec java -Xmx64m -jar "${'$'}APP_HOME/gradle/wrapper/gradle-wrapper.jar" "${'$'}@"
    """.trimIndent() + "\n"

    private fun fallbackWindowsGradlewBat(): String = """
        @if "%DEBUG%"=="" @echo off
        set DIRNAME=%~dp0
        java -Xmx64m -jar "%DIRNAME%gradle\wrapper\gradle-wrapper.jar" %*
    """.trimIndent() + "\r\n"
}
