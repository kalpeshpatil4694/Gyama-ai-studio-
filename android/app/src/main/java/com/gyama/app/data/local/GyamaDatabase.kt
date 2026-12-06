package com.gyama.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.core.ai.ApiFormat
import com.gyama.app.core.ai.AuthType
import com.gyama.app.core.ai.EntitlementPlanType
import com.gyama.app.core.ai.EntitlementVerificationStatus
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.ModelAvailabilityStatus
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.data.local.dao.AiApiKeyDao
import com.gyama.app.data.local.dao.AiChatDao
import com.gyama.app.data.local.dao.AiEntitlementDao
import com.gyama.app.data.local.dao.AiModelDao
import com.gyama.app.data.local.dao.AiProviderDao
import com.gyama.app.data.local.dao.AiQuotaUsageDao
import com.gyama.app.data.local.dao.DeliverableDao
import com.gyama.app.data.local.dao.FounderApprovalDao
import com.gyama.app.data.local.dao.NotificationDao
import com.gyama.app.data.local.dao.OperationalKnowledgeDao
import com.gyama.app.data.local.dao.ProjectDao
import com.gyama.app.data.local.dao.ProjectMemoryDao
import com.gyama.app.data.local.dao.ResourceRegisterDao
import com.gyama.app.data.local.dao.SelfAuditReportDao
import com.gyama.app.data.local.dao.TaskDao
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiChatMessageEntity
import com.gyama.app.data.local.entity.AiEntitlementEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.AiQuotaUsageEntity
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.FounderApprovalEntity
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.OperationalKnowledgeEntity
import com.gyama.app.data.local.entity.ProjectEntity
import com.gyama.app.data.local.entity.ProjectMemoryEntity
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.data.local.entity.SelfAuditReportEntity
import com.gyama.app.data.local.entity.TaskEntity

class GyamaConverters {
    @TypeConverter fun fromProjectStatus(value: ProjectStatus): String = value.name
    @TypeConverter fun toProjectStatus(value: String): ProjectStatus =
        runCatching { ProjectStatus.valueOf(value) }.getOrDefault(ProjectStatus.PLANNING)

    @TypeConverter fun fromTaskStatus(value: TaskStatus): String = value.name
    @TypeConverter fun toTaskStatus(value: String): TaskStatus =
        runCatching { TaskStatus.valueOf(value) }.getOrDefault(TaskStatus.TODO)

    @TypeConverter fun fromProjectPriority(value: ProjectPriority): String = value.name
    @TypeConverter fun toProjectPriority(value: String): ProjectPriority =
        runCatching { ProjectPriority.valueOf(value) }.getOrDefault(ProjectPriority.MEDIUM)

    @TypeConverter fun fromApiFormat(value: ApiFormat): String = value.name
    @TypeConverter fun toApiFormat(value: String): ApiFormat =
        runCatching { ApiFormat.valueOf(value) }.getOrDefault(ApiFormat.OPENAI_COMPATIBLE)

    @TypeConverter fun fromAuthType(value: AuthType): String = value.name
    @TypeConverter fun toAuthType(value: String): AuthType =
        runCatching { AuthType.valueOf(value) }.getOrDefault(AuthType.BEARER_TOKEN)

    @TypeConverter fun fromFreeTierStatus(value: FreeTierStatus): String = value.name
    @TypeConverter fun toFreeTierStatus(value: String): FreeTierStatus =
        runCatching { FreeTierStatus.valueOf(value) }.getOrDefault(FreeTierStatus.UNKNOWN)

    @TypeConverter fun fromProviderHealthStatus(value: ProviderHealthStatus): String = value.name
    @TypeConverter fun toProviderHealthStatus(value: String): ProviderHealthStatus =
        runCatching { ProviderHealthStatus.valueOf(value) }.getOrDefault(ProviderHealthStatus.NOT_CONNECTED)

    @TypeConverter fun fromAiTaskType(value: AiTaskType): String = value.name
    @TypeConverter fun toAiTaskType(value: String): AiTaskType =
        runCatching { AiTaskType.valueOf(value) }.getOrDefault(AiTaskType.GENERAL_CHAT)

    @TypeConverter fun fromModelAvailabilityStatus(value: ModelAvailabilityStatus): String = value.name
    @TypeConverter fun toModelAvailabilityStatus(value: String): ModelAvailabilityStatus =
        runCatching { ModelAvailabilityStatus.valueOf(value) }.getOrDefault(ModelAvailabilityStatus.UNKNOWN_CHECKING)

    @TypeConverter fun fromEntitlementPlanType(value: EntitlementPlanType): String = value.name
    @TypeConverter fun toEntitlementPlanType(value: String): EntitlementPlanType =
        runCatching { EntitlementPlanType.valueOf(value) }.getOrDefault(EntitlementPlanType.OTHER)

    @TypeConverter fun fromEntitlementVerificationStatus(value: EntitlementVerificationStatus): String = value.name
    @TypeConverter fun toEntitlementVerificationStatus(value: String): EntitlementVerificationStatus =
        runCatching { EntitlementVerificationStatus.valueOf(value) }.getOrDefault(EntitlementVerificationStatus.USER_DECLARED_NOT_VERIFIED)
}

@Database(
    entities = [
        ProjectEntity::class,
        TaskEntity::class,
        NotificationEntity::class,
        DeliverableFileEntity::class,
        AiProviderEntity::class,
        AiApiKeyEntity::class,
        AiModelEntity::class,
        AiEntitlementEntity::class,
        AiQuotaUsageEntity::class,
        AiChatMessageEntity::class,
        OperationalKnowledgeEntity::class,
        FounderApprovalEntity::class,
        ResourceRegisterEntity::class,
        ProjectMemoryEntity::class,
        SelfAuditReportEntity::class
    ],
    version = 6,
    exportSchema = false
)
@TypeConverters(GyamaConverters::class)
abstract class GyamaDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun taskDao(): TaskDao
    abstract fun notificationDao(): NotificationDao
    abstract fun deliverableDao(): DeliverableDao

    // Phase 2.1 + Universal Provider Intelligence DAOs
    abstract fun aiProviderDao(): AiProviderDao
    abstract fun aiApiKeyDao(): AiApiKeyDao
    abstract fun aiModelDao(): AiModelDao
    abstract fun aiEntitlementDao(): AiEntitlementDao
    abstract fun aiQuotaUsageDao(): AiQuotaUsageDao
    abstract fun aiChatDao(): AiChatDao
    abstract fun operationalKnowledgeDao(): OperationalKnowledgeDao

    // v5 Autonomous Company Registers, Approvals, Project Memory & Self-Audit DAOs
    abstract fun founderApprovalDao(): FounderApprovalDao
    abstract fun resourceRegisterDao(): ResourceRegisterDao
    abstract fun projectMemoryDao(): ProjectMemoryDao
    abstract fun selfAuditReportDao(): SelfAuditReportDao

    companion object {
        @Volatile
        private var INSTANCE: GyamaDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_providers` (
                        `id` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `isBuiltIn` INTEGER NOT NULL,
                        `officialWebsiteUrl` TEXT NOT NULL,
                        `officialDocsUrl` TEXT NOT NULL,
                        `apiKeyPageUrl` TEXT NOT NULL,
                        `baseUrl` TEXT NOT NULL,
                        `modelsEndpoint` TEXT NOT NULL,
                        `apiFormat` TEXT NOT NULL,
                        `authType` TEXT NOT NULL,
                        `customAuthHeaderName` TEXT NOT NULL,
                        `nonSecretHeadersJson` TEXT NOT NULL,
                        `supportsModelDiscovery` INTEGER NOT NULL,
                        `freeTierStatus` TEXT NOT NULL,
                        `freeQuotaDocs` TEXT NOT NULL,
                        `rateLimitDocs` TEXT NOT NULL,
                        `lastVerifiedDate` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `isManuallyPaused` INTEGER NOT NULL,
                        `allowUnknownCostApproval` INTEGER NOT NULL,
                        `priorityOrder` INTEGER NOT NULL,
                        `healthStatus` TEXT NOT NULL,
                        `requestCountEstimate` INTEGER NOT NULL,
                        `totalTokensReported` INTEGER NOT NULL,
                        `providerReportedQuota` TEXT NOT NULL,
                        `lastSuccessAt` INTEGER,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_api_keys` (
                        `id` TEXT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `nickname` TEXT NOT NULL,
                        `maskedHint` TEXT NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `healthStatus` TEXT NOT NULL,
                        `lastSuccessAt` INTEGER,
                        `lastError` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`),
                        FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_api_keys_providerId` ON `ai_api_keys` (`providerId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_models` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `contextWindow` INTEGER,
                        `supportsJsonMode` INTEGER NOT NULL,
                        `supportsVision` INTEGER NOT NULL,
                        `supportsTools` INTEGER NOT NULL,
                        `supportsStreaming` INTEGER NOT NULL,
                        `isFreeVerified` INTEGER NOT NULL,
                        `isEnabled` INTEGER NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `isDiscovered` INTEGER NOT NULL,
                        `lastTestStatus` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_models_providerId` ON `ai_models` (`providerId`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_models_providerId_modelId` ON `ai_models` (`providerId`, `modelId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_chat_messages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `role` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `providerId` TEXT,
                        `providerName` TEXT,
                        `modelId` TEXT,
                        `taskType` TEXT NOT NULL,
                        `totalTokens` INTEGER,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `operational_knowledge` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `taskType` TEXT NOT NULL,
                        `succeeded` INTEGER NOT NULL,
                        `summary` TEXT NOT NULL,
                        `failureReason` TEXT,
                        `isUserVerified` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Non-destructive migration from v2 to v3 adding universal provider intelligence,
         * rich model metadata, entitlements, quota usage tracking, and failure recovery fields.
         */
        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // ai_providers additions
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `lastCatalogRefreshAt` INTEGER")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `lastCatalogFailedAt` INTEGER")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `catalogDataSource` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `catalogVersionTag` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `nextScheduledRefreshAt` INTEGER")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `accountPlanName` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `accountCreditsRemainingUsd` REAL")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `paidUsageEnabled` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `paidMaxSpendUsd` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `paidSpentUsd` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `paidPeriod` TEXT NOT NULL DEFAULT 'MONTHLY'")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `paidPerTaskLimitUsd` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `paidHardCapSupportedByProvider` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `rpmLimit` INTEGER")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `rpdLimit` INTEGER")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `tpmLimit` INTEGER")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `tpdLimit` INTEGER")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `monthlyRequestLimit` INTEGER")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `monthlyTokenLimit` INTEGER")
                db.execSQL("ALTER TABLE `ai_providers` ADD COLUMN `quotaResetAt` INTEGER")

                // ai_models additions
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `modelFamily` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `maxOutputTokens` INTEGER")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `inputPricePerMillionUsd` REAL")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `outputPricePerMillionUsd` REAL")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `freeTierEligible` INTEGER")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `accountAccessStatus` TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `supportedEndpoint` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `supportsAudio` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `supportsEmbeddings` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `supportsReasoning` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `availabilityStatus` TEXT NOT NULL DEFAULT 'UNKNOWN_CHECKING'")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `statusReason` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `paidUsageApproved` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `paidMaxSpendUsd` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `paidSpentUsd` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `lastVerifiedAt` INTEGER")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `capabilityTestSummary` TEXT NOT NULL DEFAULT ''")

                // operational_knowledge additions
                db.execSQL("ALTER TABLE `operational_knowledge` ADD COLUMN `errorCategory` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `operational_knowledge` ADD COLUMN `httpStatus` INTEGER")
                db.execSQL("ALTER TABLE `operational_knowledge` ADD COLUMN `safeErrorCode` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `operational_knowledge` ADD COLUMN `recoveryAction` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `operational_knowledge` ADD COLUMN `recoverySucceeded` INTEGER")

                // New entitlements table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_entitlements` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `planType` TEXT NOT NULL,
                        `planName` TEXT NOT NULL,
                        `verificationSource` TEXT NOT NULL,
                        `verificationStatus` TEXT NOT NULL,
                        `validFrom` INTEGER,
                        `validUntil` INTEGER,
                        `includedModelsCsv` TEXT NOT NULL,
                        `includedUsageSummary` TEXT NOT NULL,
                        `restrictionsNote` TEXT NOT NULL,
                        `resetPeriod` TEXT NOT NULL,
                        `creditsRemainingUsd` REAL,
                        `spendLimitUsd` REAL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`providerId`) REFERENCES `ai_providers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_entitlements_providerId` ON `ai_entitlements` (`providerId`)")

                // New quota usage table
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `ai_quota_usage` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `providerId` TEXT NOT NULL,
                        `keyId` TEXT NOT NULL,
                        `modelId` TEXT NOT NULL,
                        `periodKey` TEXT NOT NULL,
                        `taskType` TEXT NOT NULL,
                        `requestCount` INTEGER NOT NULL,
                        `promptTokens` INTEGER NOT NULL,
                        `completionTokens` INTEGER NOT NULL,
                        `totalTokens` INTEGER NOT NULL,
                        `estimatedCostUsd` REAL NOT NULL,
                        `providerRemainingRequests` INTEGER,
                        `providerLimitRequests` INTEGER,
                        `providerRemainingTokens` INTEGER,
                        `providerLimitTokens` INTEGER,
                        `resetAtMillis` INTEGER,
                        `lastErrorCode` TEXT,
                        `cooldownUntilMillis` INTEGER,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_quota_usage_providerId_keyId_modelId_periodKey_taskType` " +
                        "ON `ai_quota_usage` (`providerId`, `keyId`, `modelId`, `periodKey`, `taskType`)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_ai_quota_usage_providerId` ON `ai_quota_usage` (`providerId`)")
            }
        }

        /**
         * Non-destructive migration from v3 to v4 adding per-model intelligence,
         * live inference timestamps, retry eligibility, and latency telemetry.
         */
        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `lastCheckedAt` INTEGER")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `lastSuccessfulInferenceAt` INTEGER")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `lastErrorCategory` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `retryEligible` INTEGER NOT NULL DEFAULT 1")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `successCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `failureCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `avgLatencyMs` INTEGER")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `lastLatencyMs` INTEGER")
                db.execSQL("ALTER TABLE `ai_models` ADD COLUMN `isChatCapable` INTEGER NOT NULL DEFAULT 1")
            }
        }

        /**
         * Non-destructive migration from v4 to v5 adding founder approval gates,
         * five zero-cost resource registers, project memory lifecycle tracking, and self-audit reports.
         */
        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `founder_approvals` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER NOT NULL,
                        `runId` TEXT NOT NULL,
                        `stageName` TEXT NOT NULL,
                        `gateTitle` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `founderNote` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `decidedAt` INTEGER
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_founder_approvals_projectId` ON `founder_approvals` (`projectId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_founder_approvals_runId` ON `founder_approvals` (`runId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `resource_registers` (
                        `id` TEXT NOT NULL,
                        `category` TEXT NOT NULL,
                        `providerName` TEXT NOT NULL,
                        `serviceType` TEXT NOT NULL,
                        `tierPolicy` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `endpointUrl` TEXT NOT NULL,
                        `freeLimitSummary` TEXT NOT NULL,
                        `lastCheckedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_resource_registers_category` ON `resource_registers` (`category`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_memories` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `projectId` INTEGER NOT NULL,
                        `versionTag` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `architectureDecisions` TEXT NOT NULL,
                        `deliveredArtifactsJson` TEXT NOT NULL,
                        `maintenanceStatus` TEXT NOT NULL,
                        `lastHealthCheckAt` INTEGER,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_project_memories_projectId` ON `project_memories` (`projectId`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `self_audit_reports` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `scope` TEXT NOT NULL,
                        `totalRunsAnalyzed` INTEGER NOT NULL,
                        `completionRatePercent` INTEGER NOT NULL,
                        `avgFixAttempts` REAL NOT NULL,
                        `verifiedFixRatePercent` INTEGER NOT NULL,
                        `topFailureCategories` TEXT NOT NULL,
                        `recommendations` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * Non-destructive migration from v5 to v6 extending the general resource register with
         * lifecycle states, verification provenance, expiry, quota/capacity and custom-resource
         * metadata. Existing rows (including user-added ones) are preserved; no table is dropped.
         */
        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `state` TEXT NOT NULL DEFAULT 'UNKNOWN'")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `verificationStatus` TEXT NOT NULL DEFAULT 'UNVERIFIED'")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `isVerified` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `lastVerifiedAt` INTEGER")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `lastHealthCheckAt` INTEGER")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `expiresAt` INTEGER")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `quotaLimit` INTEGER")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `quotaRemaining` INTEGER")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `quotaResetAt` INTEGER")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `capacitySummary` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `usageSummary` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `lastError` TEXT")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `freeTierConditions` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `capabilitiesCsv` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `platformScope` TEXT NOT NULL DEFAULT 'ANDROID_LOCAL'")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `isCustom` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `createdAt` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `resource_registers` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")

                // Backfill lifecycle state honestly from the legacy verification column.
                // Only previously remote-verified rows become VERIFIED_FREE/VERIFIED.
                db.execSQL(
                    "UPDATE `resource_registers` SET " +
                        "`state` = CASE `status` " +
                        "WHEN 'VERIFIED_FREE' THEN 'VERIFIED_FREE' " +
                        "WHEN 'CONNECTED' THEN 'CONNECTED' " +
                        "WHEN 'NOT_CONNECTED' THEN 'NOT_CONNECTED' " +
                        "WHEN 'CONFIG_REQUIRED' THEN 'WAITING_FOR_FREE_RESOURCE' " +
                        "WHEN 'BLOCKED_PAID' THEN 'UNAVAILABLE' " +
                        "ELSE 'UNKNOWN' END, " +
                        "`verificationStatus` = CASE WHEN `status` = 'VERIFIED_FREE' THEN 'VERIFIED' ELSE 'UNVERIFIED' END, " +
                        "`isVerified` = CASE WHEN `status` = 'VERIFIED_FREE' THEN 1 ELSE 0 END, " +
                        "`lastVerifiedAt` = CASE WHEN `status` = 'VERIFIED_FREE' THEN `lastCheckedAt` ELSE NULL END, " +
                        "`updatedAt` = COALESCE(`lastCheckedAt`, 0)"
                )

                // Correct the misleading legacy ZIP entry: a local ZIP export is NOT an APK build.
                db.execSQL(
                    "UPDATE `resource_registers` SET " +
                        "`providerName` = 'GYAMA Local Source ZIP Export', " +
                        "`serviceType` = 'On-Device Source ZIP Packaging & SHA-256 Export (no APK build)', " +
                        "`freeLimitSummary` = 'Verified source ZIP deliverables on-device; APK compilation requires a JDK/Android SDK/Gradle environment', " +
                        "`capabilitiesCsv` = 'SOURCE_ZIP_EXPORT,LOCAL_SHA256_VERIFICATION', " +
                        "`platformScope` = 'ANDROID_LOCAL' " +
                        "WHERE `id` = 'dist_local_zip_apk'"
                )
            }
        }

        fun getInstance(context: Context): GyamaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GyamaDatabase::class.java,
                    "gyama_local.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
