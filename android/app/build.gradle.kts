plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.gyama.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.gyama.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "2.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    val repoUrl = System.getenv("ROBOLECTRIC_DEPENDENCY_REPO_URL")
        ?.takeIf { it.isNotBlank() }
        ?: "https://repo.maven.apache.org/maven2"

    val repoId = System.getenv("ROBOLECTRIC_DEPENDENCY_REPO_ID")
        ?.takeIf { it.isNotBlank() }
        ?: "apache-maven-central"

    systemProperty("robolectric.dependency.repo.url", repoUrl)
    systemProperty("robolectric.dependency.repo.id", repoId)

    System.getenv("ROBOLECTRIC_DEPENDENCY_DIR")
        ?.takeIf { it.isNotBlank() }
        ?.let { dir ->
            systemProperty("robolectric.dependency.dir", dir)
        }
}

dependencies {
    // Core AndroidX
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.activity:activity-compose:1.10.1")

    // Jetpack Compose + Material 3
    val composeBom = platform("androidx.compose:compose-bom:2025.04.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    // Navigation Compose (2.9.0 is the max line compatible with compileSdk 35 + AGP 8.8.2; 2.10+ requires SDK 37 / AGP 9.1)
    implementation("androidx.navigation:navigation-compose:2.9.0")

    // Local Database — Room 2.8.5 (Kotlin 2.0 + KSP compatible, 100% Free, Offline-First)
    val roomVersion = "2.8.5"
    implementation("androidx.room:room-runtime:$roomVersion")
    implementation("androidx.room:room-ktx:$roomVersion")
    ksp("androidx.room:room-compiler:$roomVersion")

    // Local Settings (API keys use hardware-backed AndroidKeyStore AES-256-GCM directly in SecurePrefs)
    implementation("androidx.datastore:datastore-preferences:1.2.1")

    // Background Local Backup — WorkManager
    implementation("androidx.work:work-runtime-ktx:2.12.0")

    // Automated Unit Tests (Free, Local)
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core-ktx:1.7.0")

    // Compose Preview Tooling
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
