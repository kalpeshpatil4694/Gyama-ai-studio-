package com.gyama.app.core.future

import com.gyama.app.core.ai.AiHttpClient
import com.gyama.app.core.ai.HttpUrlConnectionAiHttpClient
import com.gyama.app.core.ai.ProviderSecurityValidator
import com.gyama.app.core.factory.FactoryDeliveryStageStatus
import com.gyama.app.core.factory.FactoryProjectRun
import com.gyama.app.core.factory.TargetRuntimePlatform
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.dao.ResourceRegisterDao
import com.gyama.app.data.local.entity.GeneralResourceState
import com.gyama.app.data.local.entity.ResourceConnectionState
import com.gyama.app.data.local.entity.ResourcePlatformScope
import com.gyama.app.data.local.entity.ResourceRegisterCategory
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.data.local.entity.ResourceTierPolicy
import com.gyama.app.data.local.entity.ResourceVerificationStatus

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
            providerName = "GYAMA Local Source ZIP Export",
            serviceType = "On-Device Source ZIP Packaging & SHA-256 Export (no APK build)",
            tierPolicy = ResourceTierPolicy.OPEN_SOURCE.name,
            status = ResourceConnectionState.VERIFIED_FREE.name,
            endpointUrl = "https://developer.android.com/tools/apksigner",
            freeLimitSummary = "Verified source ZIP deliverables on-device; APK compilation requires a JDK/Android SDK/Gradle environment",
            lastCheckedAt = now,
            capabilitiesCsv = "SOURCE_ZIP_EXPORT,LOCAL_SHA256_VERIFICATION",
            capacitySummary = "Source ZIP export only — not an APK build capability"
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
        ),

        // Batch 2B: Android APK build capability is tracked separately from ZIP export.
        // It is UNVERIFIED and UNAVAILABLE unless a real JDK 17 + Android SDK + Gradle
        // toolchain is detected by the local toolchain detector.
        ResourceRegisterEntity(
            id = "build_android_apk_local",
            category = ResourceRegisterCategory.COMPUTE_CI.name,
            providerName = "Android APK Build Toolchain",
            serviceType = "JDK 17 + Android SDK + Gradle APK compilation (host/CI only)",
            tierPolicy = ResourceTierPolicy.FREE_TIER.name,
            status = ResourceConnectionState.NOT_CONNECTED.name,
            endpointUrl = "https://developer.android.com/studio",
            freeLimitSummary = "Open-source toolchain with zero licence cost; cannot execute inside the Android app runtime",
            lastCheckedAt = null,
            state = GeneralResourceState.UNAVAILABLE.name,
            verificationStatus = ResourceVerificationStatus.UNVERIFIED.name,
            isVerified = false,
            platformScope = ResourcePlatformScope.HOST_ONLY.name,
            capabilitiesCsv = "ANDROID_APK_BUILD",
            freeTierConditions = "Free external runner required: GitHub Actions free minutes or a desktop JDK 17 + Android SDK + Gradle",
            capacitySummary = "Not detected on device"
        )
    ).map { it.withV6Defaults(now) }

    /**
     * Backfills honest v6 defaults for a freshly seeded catalog row.
     * Only legacy VERIFIED_FREE rows are considered verified; everything remote starts unverified.
     */
    private fun ResourceRegisterEntity.withV6Defaults(now: Long): ResourceRegisterEntity {
        val legacyVerified = status == ResourceConnectionState.VERIFIED_FREE.name
        val explicitState = state != GeneralResourceState.UNKNOWN.name
        return copy(
            state = if (explicitState) {
                state
            } else when {
                legacyVerified -> GeneralResourceState.VERIFIED_FREE.name
                status == ResourceConnectionState.CONFIG_REQUIRED.name -> GeneralResourceState.WAITING_FOR_FREE_RESOURCE.name
                status == ResourceConnectionState.NOT_CONNECTED.name -> GeneralResourceState.NOT_CONNECTED.name
                status == ResourceConnectionState.BLOCKED_PAID.name -> GeneralResourceState.UNAVAILABLE.name
                else -> GeneralResourceState.UNKNOWN.name
            },
            verificationStatus = if (explicitState) {
                verificationStatus
            } else if (legacyVerified) {
                ResourceVerificationStatus.VERIFIED.name
            } else {
                ResourceVerificationStatus.UNVERIFIED.name
            },
            isVerified = if (explicitState) isVerified else legacyVerified,
            lastVerifiedAt = if (explicitState) lastVerifiedAt else lastCheckedAt.takeIf { legacyVerified },
            platformScope = if (platformScope != ResourcePlatformScope.ANDROID_LOCAL.name) {
                platformScope
            } else if (tierPolicy == ResourceTierPolicy.FREE_TIER.name) {
                ResourcePlatformScope.REMOTE_SERVICE.name
            } else {
                ResourcePlatformScope.ANDROID_LOCAL.name
            },
            createdAt = if (createdAt > 0L) createdAt else now,
            updatedAt = now
        )
    }

    suspend fun seedIfNeeded(dao: ResourceRegisterDao, apiKeyManager: ApiKeyManager? = null) {
        val now = System.currentTimeMillis()
        // Never mark remote cloud resources VERIFIED_FREE on local key presence alone; remote verification is required.
        builtInEntries(now).forEach { base ->
            dao.insertIfAbsent(base)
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
        var cachedGitHubProbe: Result<com.gyama.app.core.ai.AiHttpResponse>? = null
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
                        val pat = apiKeyManager.getSecretForTransport(GITHUB_ACTIONS_PAT_KEY_ID).orEmpty().trim()
                        if (pat.length < 10) {
                            ResourceConnectionState.CONFIG_REQUIRED.name
                        } else {
                            val probe = cachedGitHubProbe ?: httpClient.get(
                                url = "https://api.github.com/rate_limit",
                                headers = mapOf(
                                    "Authorization" to "Bearer $pat",
                                    "Accept" to "application/vnd.github+json"
                                )
                            ).also { cachedGitHubProbe = it }
                            val resp = probe.getOrNull()
                            if (resp != null && isVerifiedGitHubProbeResponse(res.id, resp)) {
                                ResourceConnectionState.VERIFIED_FREE.name
                            } else {
                                ResourceConnectionState.CONFIG_REQUIRED.name
                            }
                        }
                    } else {
                        // Offline refresh must never fabricate VERIFIED_FREE; preserve only prior verified check.
                        if (res.status == ResourceConnectionState.VERIFIED_FREE.name && res.lastCheckedAt != null) {
                            ResourceConnectionState.VERIFIED_FREE.name
                        } else {
                            ResourceConnectionState.CONFIG_REQUIRED.name
                        }
                    }
                }
                else -> ResourceConnectionState.NOT_CONNECTED.name
            }
            val checkedAt = if (!probeRemoteReachability &&
                nextStatus == ResourceConnectionState.VERIFIED_FREE.name &&
                res.tierPolicy != ResourceTierPolicy.OPEN_SOURCE.name
            ) {
                res.lastCheckedAt ?: now
            } else {
                now
            }
            dao.upsert(res.copy(status = nextStatus, lastCheckedAt = checkedAt))
        }
        return dao.getAllResourcesSnapshot()
    }

    private fun isVerifiedGitHubProbeResponse(
        resourceId: String,
        resp: com.gyama.app.core.ai.AiHttpResponse
    ): Boolean {
        if (resp.statusCode !in 200..299) return false
        val rateLimitHeader = resp.headers.entries
            .firstOrNull { it.key.equals("x-ratelimit-limit", ignoreCase = true) }
            ?.value?.trim()?.toIntOrNull()
        if (rateLimitHeader != null && rateLimitHeader <= 60) {
            // Unauthenticated GitHub fallback cap (60/hr) must never pass as verified token
            return false
        }
        val bodyTrimmed = resp.body.trim()
        if (bodyTrimmed.startsWith("{")) {
            val coreLimit = runCatching {
                val root = org.json.JSONObject(bodyTrimmed)
                root.optJSONObject("rate")?.optInt("limit", -1)
                    ?.takeIf { it >= 0 }
                    ?: root.optJSONObject("resources")?.optJSONObject("core")?.optInt("limit", -1)
            }.getOrNull()
            if (coreLimit != null && coreLimit in 0..60) {
                return false
            }
        }
        val scopeHeaderEntry = resp.headers.entries
            .firstOrNull { it.key.equals("x-oauth-scopes", ignoreCase = true) }
        if (scopeHeaderEntry != null) {
            val scopes = scopeHeaderEntry.value
                .split(",")
                .map { it.trim().lowercase() }
                .filter { it.isNotEmpty() }
                .toSet()
            return when (resourceId) {
                "ci_github_actions" -> "workflow" in scopes || "repo" in scopes
                "host_github_pages", "dist_github_releases" -> "repo" in scopes || "public_repo" in scopes
                else -> "repo" in scopes
            }
        }
        return true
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
