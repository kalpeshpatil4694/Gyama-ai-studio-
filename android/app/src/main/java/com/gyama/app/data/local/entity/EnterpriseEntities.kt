package com.gyama.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class FounderApprovalStatus {
    PENDING,
    APPROVED,
    REVISION_REQUESTED,
    REJECTED
}

enum class ResourceRegisterCategory {
    COMPUTE_CI,
    HOSTING_EDGE,
    DATABASE_STORAGE,
    AUTH_DOMAINS_SECRETS,
    MONITORING_DISTRIBUTION
}

/**
 * Canonical general-resource lifecycle states introduced in Room schema v6.
 * The legacy [ResourceConnectionState] column is preserved unchanged so Batch 1/2 data
 * and existing provider verification logic keep working during the upgrade.
 */
enum class GeneralResourceState {
    AVAILABLE,
    VERIFIED_FREE,
    CONNECTED,
    NOT_CONNECTED,
    UNAVAILABLE,
    EXPIRED,
    SUSPENDED,
    QUOTA_EXHAUSTED,
    UNKNOWN,
    ERROR,
    WAITING_FOR_FREE_RESOURCE
}

/** Verification is explicit: a resource is only VERIFIED after a real local or remote check. */
enum class ResourceVerificationStatus {
    VERIFIED,
    UNVERIFIED,
    FAILED
}

/**
 * Where a capability actually runs. GYAMA must never present a host/desktop-only tool
 * or remote service as if it were installed on the Android device.
 */
enum class ResourcePlatformScope {
    ANDROID_LOCAL,
    REMOTE_SERVICE,
    HOST_ONLY
}

enum class ResourceTierPolicy {
    FREE_TIER,
    OPEN_SOURCE,
    PAID
}

enum class ResourceConnectionState {
    NOT_CONNECTED,
    VERIFIED_FREE,
    CONFIG_REQUIRED,
    BLOCKED_PAID
}

@Entity(
    tableName = "founder_approvals",
    indices = [Index("projectId"), Index("runId")]
)
data class FounderApprovalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val runId: String,
    val stageName: String,
    val gateTitle: String,
    val summary: String,
    val status: String = FounderApprovalStatus.PENDING.name,
    val founderNote: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val decidedAt: Long? = null
)

@Entity(
    tableName = "resource_registers",
    indices = [Index("category")]
)
data class ResourceRegisterEntity(
    @PrimaryKey val id: String,
    val category: String,
    val providerName: String,
    val serviceType: String,
    val tierPolicy: String,
    val status: String,
    val endpointUrl: String,
    val freeLimitSummary: String,
    val lastCheckedAt: Long? = null,

    // ---- Batch 2B (schema v6) general resource register fields ----
    @ColumnInfo(defaultValue = "UNKNOWN") val state: String = GeneralResourceState.UNKNOWN.name,
    @ColumnInfo(defaultValue = "UNVERIFIED") val verificationStatus: String = ResourceVerificationStatus.UNVERIFIED.name,
    @ColumnInfo(defaultValue = "0") val isVerified: Boolean = false,
    val lastVerifiedAt: Long? = null,
    val lastHealthCheckAt: Long? = null,
    val expiresAt: Long? = null,
    val quotaLimit: Long? = null,
    val quotaRemaining: Long? = null,
    val quotaResetAt: Long? = null,
    @ColumnInfo(defaultValue = "") val capacitySummary: String = "",
    @ColumnInfo(defaultValue = "") val usageSummary: String = "",
    val lastError: String? = null,
    @ColumnInfo(defaultValue = "") val freeTierConditions: String = "",
    @ColumnInfo(defaultValue = "") val capabilitiesCsv: String = "",
    @ColumnInfo(defaultValue = "ANDROID_LOCAL") val platformScope: String = ResourcePlatformScope.ANDROID_LOCAL.name,
    @ColumnInfo(defaultValue = "0") val isCustom: Boolean = false,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0L,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0L
)

@Entity(
    tableName = "project_memories",
    indices = [Index(value = ["projectId"], unique = true)]
)
data class ProjectMemoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val projectId: Long,
    val versionTag: String,
    val summary: String,
    val architectureDecisions: String,
    val deliveredArtifactsJson: String,
    val maintenanceStatus: String = "ACTIVE",
    val lastHealthCheckAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "self_audit_reports")
data class SelfAuditReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val scope: String,
    val totalRunsAnalyzed: Int,
    val completionRatePercent: Int,
    val avgFixAttempts: Double,
    val verifiedFixRatePercent: Int,
    val topFailureCategories: String,
    val recommendations: String,
    val createdAt: Long = System.currentTimeMillis()
)
