package com.gyama.app.data.local.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.ai.ApiFormat
import com.gyama.app.core.ai.AuthType
import com.gyama.app.core.ai.FreeTierStatus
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
    val createdAt: Long = System.currentTimeMillis()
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
    val createdAt: Long = System.currentTimeMillis()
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
    val createdAt: Long = System.currentTimeMillis()
)
