package com.gyama.app.core.future

import com.gyama.app.core.device.ResourceEnvironmentSnapshot
import com.gyama.app.core.security.ApiKeyManager
import com.gyama.app.data.local.dao.ResourceRegisterDao
import com.gyama.app.data.local.entity.GeneralResourceState
import com.gyama.app.data.local.entity.ResourcePlatformScope
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.data.local.entity.ResourceTierPolicy
import com.gyama.app.data.local.entity.ResourceVerificationStatus

data class ResourceHealthRefreshReport(
    val resources: List<ResourceRegisterEntity>,
    val refreshedAtMillis: Long,
    val remoteProbesAttempted: Int = 0,
    val errors: List<String> = emptyList()
)

/**
 * Batch 2B general resource health refresh.
 *
 * Rules enforced here:
 * - Zero-cost: PAID resources are immediately marked UNAVAILABLE and never used.
 * - No fabricated verification: only locally measured resources (or resources previously
 *   remotely verified with a scoped probe) may be VERIFIED.
 * - Quota safety: a QUOTA_EXHAUSTED resource is never re-tried before its known reset time.
 * - No network calls: the refresh reads local state only, so it can never burn quota.
 * - Custom resources are never auto-verified and never silently rewritten.
 */
object GeneralResourceHealthService {

    const val APK_BUILD_RESOURCE_ID = "build_android_apk_local"
    const val ZIP_EXPORT_RESOURCE_ID = "dist_local_zip_apk"

    private val localOpenSourceIds = setOf(
        "db_android_room",
        "sec_encrypted_prefs",
        "mon_self_audit"
    )

    suspend fun refresh(
        dao: ResourceRegisterDao,
        environment: ResourceEnvironmentSnapshot,
        apiKeyManager: ApiKeyManager? = null,
        now: Long = environment.capturedAtMillis
    ): ResourceHealthRefreshReport {
        val errors = mutableListOf<String>()
        runCatching { FreeResourceCatalog.seedIfNeeded(dao, apiKeyManager) }
            .onFailure { errors += "Seed failed: ${it::class.java.simpleName}" }

        val localEntries = runCatching { LocalDeviceResources.entries(environment, now) }
            .getOrElse {
                errors += "Local hardware probe failed: ${it::class.java.simpleName}"
                emptyList()
            }
        localEntries.forEach { entity ->
            runCatching { dao.insertIfAbsent(entity) }
                .onFailure { errors += "Local seed failed for ${entity.id}" }
        }

        val hasVerifiedPat = runCatching {
            apiKeyManager?.hasKey(FreeResourceCatalog.GITHUB_ACTIONS_PAT_KEY_ID) == true
        }.getOrDefault(false)

        val existing = runCatching { dao.getAllResourcesSnapshot() }.getOrDefault(emptyList())
        existing.forEach { resource ->
            val localFresh = localEntries.firstOrNull { it.id == resource.id }
            val next = if (localFresh != null) {
                localFresh.copy(createdAt = resource.createdAt)
            } else {
                transition(resource, environment, hasVerifiedPat, now)
            }
            if (next != resource) {
                runCatching { dao.upsert(next) }
                    .onFailure { errors += "Update failed for ${resource.id}" }
            }
        }

        val updated = runCatching { dao.getAllResourcesSnapshot() }.getOrDefault(existing)
        return ResourceHealthRefreshReport(
            resources = updated,
            refreshedAtMillis = now,
            remoteProbesAttempted = 0,
            errors = errors.toList()
        )
    }

    /**
     * Pure, testable state transition. Performs no I/O and no network calls.
     */
    fun transition(
        resource: ResourceRegisterEntity,
        environment: ResourceEnvironmentSnapshot,
        hasVerifiedPat: Boolean,
        now: Long
    ): ResourceRegisterEntity {
        val base = resource.copy(lastHealthCheckAt = now, updatedAt = now)

        if (resource.tierPolicy == ResourceTierPolicy.PAID.name) {
            return base.copy(
                state = GeneralResourceState.UNAVAILABLE.name,
                verificationStatus = ResourceVerificationStatus.UNVERIFIED.name,
                isVerified = false,
                lastVerifiedAt = null,
                lastError = "Blocked by strict zero-cost policy: paid tiers are never used."
            )
        }

        resource.expiresAt?.let { expiry ->
            if (expiry <= now) {
                return base.copy(
                    state = GeneralResourceState.EXPIRED.name,
                    verificationStatus = ResourceVerificationStatus.FAILED.name,
                    isVerified = false,
                    lastVerifiedAt = null,
                    lastError = "Resource expired at $expiry."
                )
            }
        }

        // Never re-consume a resource whose free quota is known to be exhausted.
        if ((resource.state == GeneralResourceState.QUOTA_EXHAUSTED.name ||
                resource.state == GeneralResourceState.SUSPENDED.name) &&
            resource.quotaRemaining != null && resource.quotaRemaining <= 0L
        ) {
            val resetAt = resource.quotaResetAt
            if (resetAt == null || resetAt > now) {
                return base
            }
            return base.copy(
                state = GeneralResourceState.NOT_CONNECTED.name,
                quotaRemaining = resource.quotaLimit,
                quotaResetAt = null,
                lastError = null
            )
        }

        if (resource.isCustom) {
            // User-added resources keep their declared state/verification; never auto-verified.
            return base
        }

        return when {
            resource.id == APK_BUILD_RESOURCE_ID -> {
                if (environment.toolchainAvailable) {
                    base.copy(
                        state = GeneralResourceState.AVAILABLE.name,
                        verificationStatus = ResourceVerificationStatus.VERIFIED.name,
                        isVerified = true,
                        lastVerifiedAt = now,
                        lastError = null
                    )
                } else {
                    base.copy(
                        state = GeneralResourceState.UNAVAILABLE.name,
                        verificationStatus = ResourceVerificationStatus.UNVERIFIED.name,
                        isVerified = false,
                        lastVerifiedAt = null,
                        lastError = buildString {
                            append("APK build environment not detected on this device.")
                            if (environment.toolchainMissingComponents.isNotEmpty()) {
                                append(" Missing: ${environment.toolchainMissingComponents.joinToString(", ")}.")
                            }
                            append(" Required: ${DeliveryCapabilityResolver.EXTERNAL_FREE_BUILD_ENV}.")
                        }
                    )
                }
            }

            resource.id == ZIP_EXPORT_RESOURCE_ID -> base.copy(
                state = GeneralResourceState.VERIFIED_FREE.name,
                verificationStatus = ResourceVerificationStatus.VERIFIED.name,
                isVerified = true,
                lastVerifiedAt = now,
                capabilitiesCsv = "SOURCE_ZIP_EXPORT,LOCAL_SHA256_VERIFICATION",
                platformScope = ResourcePlatformScope.ANDROID_LOCAL.name,
                lastError = null
            )

            resource.id in localOpenSourceIds -> base.copy(
                state = GeneralResourceState.VERIFIED_FREE.name,
                verificationStatus = ResourceVerificationStatus.VERIFIED.name,
                isVerified = true,
                lastVerifiedAt = now,
                lastError = null
            )

            resource.platformScope == ResourcePlatformScope.ANDROID_LOCAL.name -> base

            hasVerifiedPat && resource.status == "VERIFIED_FREE" && resource.lastCheckedAt != null -> base.copy(
                state = GeneralResourceState.VERIFIED_FREE.name,
                verificationStatus = ResourceVerificationStatus.VERIFIED.name,
                isVerified = true,
                lastVerifiedAt = resource.lastVerifiedAt ?: resource.lastCheckedAt,
                lastError = null
            )

            resource.status == "CONFIG_REQUIRED" -> base.copy(
                state = GeneralResourceState.WAITING_FOR_FREE_RESOURCE.name,
                verificationStatus = ResourceVerificationStatus.UNVERIFIED.name,
                isVerified = false
            )

            else -> base.copy(
                state = GeneralResourceState.NOT_CONNECTED.name,
                verificationStatus = ResourceVerificationStatus.UNVERIFIED.name,
                isVerified = false
            )
        }
    }

}
