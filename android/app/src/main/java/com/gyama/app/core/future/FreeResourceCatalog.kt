package com.gyama.app.core.future

import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.HttpUrlConnectionAiHttpClient
import com.gyama.app.core.ai.ProviderSecurityValidator
import com.gyama.app.core.factory.FactoryDeliveryStageStatus
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.dao.ResourceRegisterDao
import com.gyama.app.data.local.entity.ResourceConnectionState
import com.gyama.app.data.local.entity.ResourceRegisterCategory
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.data.local.entity.ResourceTierPolicy

data class DeploymentTargetDescriptor(
    val id: String,
    val titleEn: String,
    val titleMr: String,
    val readinessState: String,
    val summaryEn: String,
    val summaryMr: String
)

/**
 * Built-in catalog of GYAMA's Five Zero-Cost Resource Registers and Deployment Targets.
 * Enforces strict ₹0 free-tier policy with zero hardcoded credentials.
 */
object FreeResourceCatalog {

    const val GITHUB_ACTIONS_PAT_KEY_ID = "github_actions_pat"

    fun builtInEntries(now: Long = System.currentTimeMillis()): List<ResourceRegisterEntity> = listOf(
        // 1. Compute / CI
        ResourceRegisterEntity(
            id = "ci_github_actions",
            category = ResourceRegisterCategory.COMPUTE_CI.name,
            providerName = "GitHub Actions",
            serviceType = "Automated Android APK & Web CI Runner",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.CONFIG_REQUIRED.name,
            endpointUrl = "https://api.github.com",
            freeLimitSummary = "2,000 CI minutes/month on public/free repositories (PAT required for dispatch)",
            lastCheckedAt = null
        ),
        ResourceRegisterEntity(
            id = "ci_gitlab",
            category = ResourceRegisterCategory.COMPUTE_CI.name,
            providerName = "GitLab CI/CD",
            serviceType = "Shared Free Pipeline Runner",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.NOT_CONNECTED.name,
            endpointUrl = "https://gitlab.com/api/v4",
            freeLimitSummary = "400 CI/CD compute minutes/month on Free tier",
            lastCheckedAt = null
        ),
        ResourceRegisterEntity(
            id = "ci_cloudflare_workers",
            category = ResourceRegisterCategory.COMPUTE_CI.name,
            providerName = "Cloudflare Workers",
            serviceType = "Serverless Edge Compute",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.NOT_CONNECTED.name,
            endpointUrl = "https://api.cloudflare.com/client/v4",
            freeLimitSummary = "100,000 free requests/day (Workers Free plan)",
            lastCheckedAt = null
        ),

        // 2. Hosting / Edge
        ResourceRegisterEntity(
            id = "host_cloudflare_pages",
            category = ResourceRegisterCategory.HOSTING_EDGE.name,
            providerName = "Cloudflare Pages",
            serviceType = "Static Web App Hosting",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.NOT_CONNECTED.name,
            endpointUrl = "https://pages.cloudflare.com",
            freeLimitSummary = "Unlimited sites, unlimited bandwidth, 500 builds/month",
            lastCheckedAt = null
        ),
        ResourceRegisterEntity(
            id = "host_github_pages",
            category = ResourceRegisterCategory.HOSTING_EDGE.name,
            providerName = "GitHub Pages",
            serviceType = "Portable Web Bundle Publishing",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.CONFIG_REQUIRED.name,
            endpointUrl = "https://pages.github.com",
            freeLimitSummary = "1 GB site storage, 100 GB/month soft bandwidth limit",
            lastCheckedAt = null
        ),
        ResourceRegisterEntity(
            id = "host_vercel_hobby",
            category = ResourceRegisterCategory.HOSTING_EDGE.name,
            providerName = "Vercel Hobby",
            serviceType = "Frontend Edge Hosting",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.NOT_CONNECTED.name,
            endpointUrl = "https://api.vercel.com",
            freeLimitSummary = "Free personal hobby deployments (non-commercial)",
            lastCheckedAt = null
        ),

        // 3. Database / Storage
        ResourceRegisterEntity(
            id = "db_android_room",
            category = ResourceRegisterCategory.DATABASE_STORAGE.name,
            providerName = "Android Room SQLite (On-Device)",
            serviceType = "Primary Local Database & Workspace",
            tierPolicy = ResourceTierPolicy.OPEN_SOURCE.name,
            status = ResourceConnectionState.VERIFIED_FREE.name,
            endpointUrl = "https://developer.android.com/jetpack/androidx/releases/room",
            freeLimitSummary = "100% offline, Apache 2.0, zero external cost or limits",
            lastCheckedAt = now
        ),
        ResourceRegisterEntity(
            id = "db_supabase_free",
            category = ResourceRegisterCategory.DATABASE_STORAGE.name,
            providerName = "Supabase Free Tier",
            serviceType = "Managed Postgres & Auth",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.NOT_CONNECTED.name,
            endpointUrl = "https://api.supabase.com",
            freeLimitSummary = "500 MB database, 50,000 MAU on Free plan",
            lastCheckedAt = null
        ),
        ResourceRegisterEntity(
            id = "db_neon_free",
            category = ResourceRegisterCategory.DATABASE_STORAGE.name,
            providerName = "Neon Serverless Postgres",
            serviceType = "Scale-to-Zero Postgres",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.NOT_CONNECTED.name,
            endpointUrl = "https://console.neon.tech/api/v2",
            freeLimitSummary = "0.5 GB storage, 190 compute hours/month on Free tier",
            lastCheckedAt = null
        ),

        // 4. Auth / Domains / Secrets
        ResourceRegisterEntity(
            id = "sec_encrypted_prefs",
            category = ResourceRegisterCategory.AUTH_DOMAINS_SECRETS.name,
            providerName = "EncryptedSharedPreferences + Android Keystore",
            serviceType = "On-Device Secret Vault",
            tierPolicy = ResourceTierPolicy.OPEN_SOURCE.name,
            status = ResourceConnectionState.VERIFIED_FREE.name,
            endpointUrl = "https://developer.android.com/reference/androidx/security/crypto/EncryptedSharedPreferences",
            freeLimitSummary = "Hardware-backed AES-256 encryption, zero backups/exports",
            lastCheckedAt = now
        ),
        ResourceRegisterEntity(
            id = "sec_cloudflare_dns",
            category = ResourceRegisterCategory.AUTH_DOMAINS_SECRETS.name,
            providerName = "Cloudflare DNS & SSL",
            serviceType = "Free Authoritative DNS & Universal SSL",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.NOT_CONNECTED.name,
            endpointUrl = "https://api.cloudflare.com/client/v4",
            freeLimitSummary = "Free authoritative DNS & TLS certificates",
            lastCheckedAt = null
        ),

        // 5. Monitoring / Distribution
        ResourceRegisterEntity(
            id = "dist_local_zip_apk",
            category = ResourceRegisterCategory.MONITORING_DISTRIBUTION.name,
            providerName = "GYAMA Local ZIP & APK Verifier",
            serviceType = "On-Device SHA-256 Packaging & Audit",
            tierPolicy = ResourceTierPolicy.OPEN_SOURCE.name,
            status = ResourceConnectionState.VERIFIED_FREE.name,
            endpointUrl = "https://developer.android.com/tools/apksigner",
            freeLimitSummary = "Verified ZIP deliverables & APK SHA-256 validation",
            lastCheckedAt = now
        ),
        ResourceRegisterEntity(
            id = "dist_github_releases",
            category = ResourceRegisterCategory.MONITORING_DISTRIBUTION.name,
            providerName = "GitHub Releases",
            serviceType = "Free Binary / APK / ZIP Distribution",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.CONFIG_REQUIRED.name,
            endpointUrl = "https://api.github.com",
            freeLimitSummary = "Unlimited release tags & up to 2 GB/asset on GitHub",
            lastCheckedAt = null
        ),
        ResourceRegisterEntity(
            id = "mon_self_audit",
            category = ResourceRegisterCategory.MONITORING_DISTRIBUTION.name,
            providerName = "GYAMA Operational Knowledge & Self-Audit",
            serviceType = "Local Telemetry & Pattern Promotion",
            tierPolicy = ResourceTierPolicy.OPEN_SOURCE.name,
            status = ResourceConnectionState.VERIFIED_FREE.name,
            endpointUrl = "https://developer.android.com/jetpack",
            freeLimitSummary = "100% local metrics with zero fabricated numbers",
            lastCheckedAt = now
        )
    )

    suspend fun seedIfNeeded(dao: ResourceRegisterDao, apiKeyManager: ApiKeyManager? = null) {
        val now = System.currentTimeMillis()
        val hasGhPat = apiKeyManager?.hasKey(GITHUB_ACTIONS_PAT_KEY_ID) == true
        builtInEntries(now).forEach { base ->
            val adjusted = if (hasGhPat && (base.id == "ci_github_actions" || base.id == "host_github_pages" || base.id == "dist_github_releases")) {
                base.copy(status = ResourceConnectionState.VERIFIED_FREE.name, lastCheckedAt = now)
            } else {
                base
            }
            dao.insertIfAbsent(adjusted)
        }
    }

    suspend fun refreshCatalogStatuses(
        dao: ResourceRegisterDao,
        apiKeyManager: ApiKeyManager,
        httpClient: AiHttpClient = HttpUrlConnectionAiHttpClient(),
        probeRemoteReachability: Boolean = false
    ): List<ResourceRegisterEntity> {
        seedIfNeeded(dao, apiKeyManager)
        val now = System.currentTimeMillis()
        val hasGhPat = apiKeyManager.hasKey(GITHUB_ACTIONS_PAT_KEY_ID)
        val all = dao.getAllResourcesSnapshot()
        all.forEach { res ->
            if (res.tierPolicy == ResourceTierPolicy.PAID.name) {
                dao.upsert(res.copy(status = ResourceConnectionState.BLOCKED_PAID.name, lastCheckedAt = now))
                return@forEach
            }
            val urlValid = ProviderSecurityValidator.validateHttpsUrl(res.endpointUrl).isValid
            if (!urlValid) {
                dao.upsert(res.copy(status = ResourceConnectionState.CONFIG_REQUIRED.name, lastCheckedAt = now))
                return@forEach
            }
            val nextStatus = when {
                res.tierPolicy == ResourceTierPolicy.OPEN_SOURCE.name -> ResourceConnectionState.VERIFIED_FREE.name
                res.id == "ci_github_actions" || res.id == "host_github_pages" || res.id == "dist_github_releases" -> {
                    if (!hasGhPat) {
                        ResourceConnectionState.CONFIG_REQUIRED.name
                    } else if (probeRemoteReachability) {
                        val pat = apiKeyManager.getSecretForTransport(GITHUB_ACTIONS_PAT_KEY_ID).orEmpty()
                        val probe = httpClient.get(
                            url = "https://api.github.com/rate_limit",
                            headers = mapOf(
                                "Authorization" to "Bearer $pat",
                                "Accept" to "application/vnd.github+json"
                            )
                        )
                        if (probe.getOrNull()?.statusCode in 200..299) {
                            ResourceConnectionState.VERIFIED_FREE.name
                        } else {
                            ResourceConnectionState.CONFIG_REQUIRED.name
                        }
                    } else {
                        ResourceConnectionState.VERIFIED_FREE.name
                    }
                }
                else -> ResourceConnectionState.NOT_CONNECTED.name
            }
            dao.upsert(res.copy(status = nextStatus, lastCheckedAt = now))
        }
        return dao.getAllResourcesSnapshot()
    }

    fun resolveDeploymentTargets(
        run: FactoryProjectRun?,
        hasGitHubPat: Boolean
    ): List<DeploymentTargetDescriptor> {
        val zipReady = run != null && run.zipDeliverablePath.isNotBlank() && run.zipSizeBytes > 0L
        val apkVerified = run?.apkReport?.verified == true
        val isWeb = run?.targetPlatform?.isWebBased ?: true
        val isAndroid = run?.targetPlatform == TargetRuntimePlatform.ANDROID_NATIVE_KOTLIN
        return listOf(
            DeploymentTargetDescriptor(
                id = "local_zip",
                titleEn = "Local Verified ZIP Package",
                titleMr = "लोकल पडताळलेले ZIP पॅकेज",
                readinessState = if (zipReady) "READY (${run!!.zipFileName})" else "PENDING BUILD",
                summaryEn = if (zipReady) "Verified artifact ready for sharing/opening." else "Run Autonomous Factory to generate verified ZIP.",
                summaryMr = if (zipReady) "पडताळलेले ZIP वितरण तयार आहे." else "ZIP पॅकेजसाठी फॅक्टरी रन पूर्ण करा."
            ),
            DeploymentTargetDescriptor(
                id = "android_apk",
                titleEn = "Android Debug / Release APK",
                titleMr = "Android APK पॅकेज",
                readinessState = when {
                    apkVerified -> "APK VERIFIED"
                    run?.deliveryStatus == FactoryDeliveryStageStatus.BUILD_BLOCKED_TOOLCHAIN -> "CLOUD CI / DESKTOP SDK NEEDED"
                    isAndroid -> "PENDING"
                    else -> "OPTIONAL (WEB TARGET)"
                },
                summaryEn = if (apkVerified) {
                    "APK verified locally with SHA-256 & manifest check."
                } else {
                    "On-device SDK unavailable; open extracted ZIP in Android Studio or delegate via GitHub Actions."
                },
                summaryMr = if (apkVerified) {
                    "APK स्थानिकरीत्या पडताळले आहे."
                } else {
                    "डिव्हाइसवर Android SDK नाही; GitHub Actions किंवा Android Studio वापरा."
                }
            ),
            DeploymentTargetDescriptor(
                id = "github_pages_cloudflare",
                titleEn = "GitHub Pages / Cloudflare Pages",
                titleMr = "GitHub Pages / Cloudflare Pages (मोफत होस्टिंग)",
                readinessState = when {
                    isWeb && zipReady && hasGitHubPat -> "READY TO PUBLISH"
                    isWeb && zipReady -> "CONFIG_REQUIRED (Connect PAT / Dashboard)"
                    else -> "MANUAL UPLOAD (Free Static Tier)"
                },
                summaryEn = "Extract portable HTML/CSS/JS ZIP and publish with ₹0 static hosting.",
                summaryMr = "वेब ZIP मधील फाईल्स मोफत स्टॅटिक होस्टिंगवर अपलोड करा."
            )
        )
    }
}
