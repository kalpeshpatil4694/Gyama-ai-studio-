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
import com.gyama.app.core.ai.FreeTierStatus
import com.gyama.app.core.ai.ProviderHealthStatus
import com.gyama.app.core.domain.ProjectPriority
import com.gyama.app.core.domain.ProjectStatus
import com.gyama.app.core.domain.TaskStatus
import com.gyama.app.data.local.dao.AiApiKeyDao
import com.gyama.app.data.local.dao.AiChatDao
import com.gyama.app.data.local.dao.AiModelDao
import com.gyama.app.data.local.dao.AiProviderDao
import com.gyama.app.data.local.dao.DeliverableDao
import com.gyama.app.data.local.dao.NotificationDao
import com.gyama.app.data.local.dao.OperationalKnowledgeDao
import com.gyama.app.data.local.dao.ProjectDao
import com.gyama.app.data.local.dao.TaskDao
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiChatMessageEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.DeliverableFileEntity
import com.gyama.app.data.local.entity.NotificationEntity
import com.gyama.app.data.local.entity.OperationalKnowledgeEntity
import com.gyama.app.data.local.entity.ProjectEntity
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
        AiChatMessageEntity::class,
        OperationalKnowledgeEntity::class
    ],
    version = 2,
    exportSchema = false
)
@TypeConverters(GyamaConverters::class)
abstract class GyamaDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun taskDao(): TaskDao
    abstract fun notificationDao(): NotificationDao
    abstract fun deliverableDao(): DeliverableDao

    // Phase 2.1 Multi-AI DAOs
    abstract fun aiProviderDao(): AiProviderDao
    abstract fun aiApiKeyDao(): AiApiKeyDao
    abstract fun aiModelDao(): AiModelDao
    abstract fun aiChatDao(): AiChatDao
    abstract fun operationalKnowledgeDao(): OperationalKnowledgeDao

    companion object {
        @Volatile
        private var INSTANCE: GyamaDatabase? = null

        /**
         * Non-destructive migration from Phase 1 (v1) to Phase 2.1 (v2).
         * Preserves all existing projects, tasks, notifications, and deliverable files.
         */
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

        fun getInstance(context: Context): GyamaDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GyamaDatabase::class.java,
                    "gyama_local.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
