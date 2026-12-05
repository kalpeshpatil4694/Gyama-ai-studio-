package com.gyama.app.data.local.entity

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
    val lastCheckedAt: Long? = null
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
