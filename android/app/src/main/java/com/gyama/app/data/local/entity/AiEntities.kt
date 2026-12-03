package com.gyama.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.ai.ApiFormat
import com.gyama.app.core.ai.AuthType
import com.gyama.app.core.ai.EntitlementPlanType
import com.gyama.app.core.ai.EntitlementVerificationStatus
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.ModelAvailabilityStatus
import com.gyama.app.core.ai.ProviderHealthStatus

@Entity(tableName = "ai_providers")
data class AiProviderEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val isBuiltIn: Boolean,
    val officialWebsiteUrl: String,
    val officialDocsUrl: String,
    val apiKeyPageUrl: String,
    val baseUrl: String,
    val modelsEndpoint: String,
    val apiFormat: ApiFormat,
    val authType: AuthType,
    val customAuthHeaderName: String = "",
    val nonSecretHeadersJson: String = "{}",
    val supportsModelDiscovery: Boolean = true,
    val freeTierStatus: FreeTierStatus = FreeTierStatus.UNKNOWN,
    val freeQuotaDocs: String = "",
    val rateLimitDocs: String = "",
    val lastVerifiedDate: String = "",
    val isEnabled: Boolean = false,
    val isManuallyPaused: Boolean = false,
    val allowUnknownCostApproval: Boolean = false,
    val priorityOrder: Int = 100,
    val healthStatus: ProviderHealthStatus = ProviderHealthStatus.NOT_CONNECTED,
    val requestCountEstimate: Int = 0,
    val totalTokensReported: Long = 0L,
    val providerReportedQuota: String = "",
    val lastSuccessAt: Long? = null,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    // v3 Universal Intelligence, Caching, Account & Paid Policy fields
    val lastCatalogRefreshAt: Long? = null,
    val lastCatalogFailedAt: Long? = null,
    val catalogDataSource: String = "",
    val catalogVersionTag: String = "",
    val nextScheduledRefreshAt: Long? = null,
    val accountPlanName: String = "",
    val accountCreditsRemainingUsd: Double? = null,
    val paidUsageEnabled: Boolean = false,
    val paidMaxSpendUsd: Double = 0.0,
    val paidSpentUsd: Double = 0.0,
    val paidPeriod: String = "MONTHLY",
    val paidPerTaskLimitUsd: Double = 0.0,
    val paidHardCapSupportedByProvider: Boolean = false,
    val rpmLimit: Int? = null,
    val rpdLimit: Int? = null,
    val tpmLimit: Int? = null,
    val tpdLimit: Long? = null,
    val monthlyRequestLimit: Int? = null,
    val monthlyTokenLimit: Long? = null,
    val quotaResetAt: Long? = null
)

/**
 * Stores ONLY non-secret key metadata in Room.
 * Raw API keys live strictly in EncryptedSharedPreferences via ApiKeyManager.
 */
@Entity(
    tableName = "ai_api_keys",
    foreignKeys = [
        ForeignKey(
            entity = AiProviderEntity::class,
            parentColumns = ["id"],
            childColumns = ["providerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["providerId"])]
)
data class AiApiKeyEntity(
    @PrimaryKey val id: String,
    val providerId: String,
    val nickname: String,
    val maskedHint: String,
    val isEnabled: Boolean = true,
    val healthStatus: ProviderHealthStatus = ProviderHealthStatus.NOT_CONNECTED,
    val lastSuccessAt: Long? = null,
    val lastError: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "ai_models",
    foreignKeys = [
        ForeignKey(
            entity = AiProviderEntity::class,
            parentColumns = ["id"],
            childColumns = ["providerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["providerId"]), Index(value = ["providerId", "modelId"], unique = true)]
)
data class AiModelEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: String,
    val modelId: String,
    val displayName: String,
    val contextWindow: Int? = null,
    val supportsJsonMode: Boolean = false,
    val supportsVision: Boolean = false,
    val supportsTools: Boolean = false,
    val supportsStreaming: Boolean = false,
    val isFreeVerified: Boolean = false,
    val isEnabled: Boolean = true,
    val isDefault: Boolean = false,
    val isDiscovered: Boolean = false,
    val lastTestStatus: ProviderHealthStatus = ProviderHealthStatus.NOT_CONNECTED,
    val createdAt: Long = System.currentTimeMillis(),
    // v3 Rich Model Intelligence & Independent Classification fields
    val modelFamily: String = "",
    val maxOutputTokens: Int? = null,
    val inputPricePerMillionUsd: Double? = null,
    val outputPricePerMillionUsd: Double? = null,
    val freeTierEligible: Boolean? = null,
    val accountAccessStatus: String = "UNKNOWN",
    val supportedEndpoint: String = "",
    val supportsAudio: Boolean = false,
    val supportsEmbeddings: Boolean = false,
    val supportsReasoning: Boolean = false,
    val availabilityStatus: ModelAvailabilityStatus = ModelAvailabilityStatus.UNKNOWN_CHECKING,
    val statusReason: String = "",
    val paidUsageApproved: Boolean = false,
    val paidMaxSpendUsd: Double = 0.0,
    val paidSpentUsd: Double = 0.0,
    val lastVerifiedAt: Long? = null,
    val capabilityTestSummary: String = "",
    // v4 Model Intelligence, Live Inference Verification, & Reliability Telemetry fields
    val lastCheckedAt: Long? = null,
    val lastSuccessfulInferenceAt: Long? = null,
    val lastErrorCategory: String = "",
    val retryEligible: Boolean = true,
    val successCount: Int = 0,
    val failureCount: Int = 0,
    val avgLatencyMs: Long? = null,
    val lastLatencyMs: Long? = null,
    val isChatCapable: Boolean = true
)

@Entity(
    tableName = "ai_entitlements",
    foreignKeys = [
        ForeignKey(
            entity = AiProviderEntity::class,
            parentColumns = ["id"],
            childColumns = ["providerId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["providerId"])]
)
data class AiEntitlementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: String,
    val planType: EntitlementPlanType,
    val planName: String,
    val verificationSource: String,
    val verificationStatus: EntitlementVerificationStatus,
    val validFrom: Long? = null,
    val validUntil: Long? = null,
    val includedModelsCsv: String = "*",
    val includedUsageSummary: String = "",
    val restrictionsNote: String = "",
    val resetPeriod: String = "MONTHLY",
    val creditsRemainingUsd: Double? = null,
    val spendLimitUsd: Double? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "ai_quota_usage",
    indices = [
        Index(value = ["providerId", "keyId", "modelId", "periodKey", "taskType"], unique = true),
        Index(value = ["providerId"])
    ]
)
data class AiQuotaUsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: String,
    val keyId: String,
    val modelId: String,
    val periodKey: String,
    val taskType: AiTaskType = AiTaskType.GENERAL_CHAT,
    val requestCount: Int = 0,
    val promptTokens: Long = 0L,
    val completionTokens: Long = 0L,
    val totalTokens: Long = 0L,
    val estimatedCostUsd: Double = 0.0,
    val providerRemainingRequests: Int? = null,
    val providerLimitRequests: Int? = null,
    val providerRemainingTokens: Long? = null,
    val providerLimitTokens: Long? = null,
    val resetAtMillis: Long? = null,
    val lastErrorCode: String? = null,
    val cooldownUntilMillis: Long? = null,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "ai_chat_messages")
data class AiChatMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val role: String, // "USER", "ASSISTANT", "ERROR"
    val content: String,
    val providerId: String? = null,
    val providerName: String? = null,
    val modelId: String? = null,
    val taskType: AiTaskType = AiTaskType.GENERAL_CHAT,
    val totalTokens: Int? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "operational_knowledge")
data class OperationalKnowledgeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val providerId: String,
    val providerName: String,
    val modelId: String,
    val taskType: AiTaskType,
    val succeeded: Boolean,
    val summary: String,
    val failureReason: String? = null,
    val isUserVerified: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    // v3 Structured failure learning & recovery fields (no secrets ever stored)
    val errorCategory: String = "",
    val httpStatus: Int? = null,
    val safeErrorCode: String = "",
    val recoveryAction: String = "",
    val recoverySucceeded: Boolean? = null
)
