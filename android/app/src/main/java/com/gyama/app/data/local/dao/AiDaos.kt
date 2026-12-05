package com.gyama.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Transaction
import com.gyama.app.core.ai.AiTaskType
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiChatMessageEntity
import com.gyama.app.data.local.entity.AiEntitlementEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
import com.gyama.app.data.local.entity.AiQuotaUsageEntity
import com.gyama.app.data.local.entity.OperationalKnowledgeEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface AiProviderDao {
    @Query("SELECT * FROM ai_providers ORDER BY priorityOrder ASC, displayName ASC")
    fun observeAllProviders(): Flow<List<AiProviderEntity>>

    @Query("SELECT * FROM ai_providers ORDER BY priorityOrder ASC, displayName ASC")
    suspend fun getAllProvidersSnapshot(): List<AiProviderEntity>

    @Query("SELECT * FROM ai_providers WHERE id = :id")
    suspend fun getProviderById(id: String): AiProviderEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(provider: AiProviderEntity): Long

    /**
     * Upsert without SQLite REPLACE semantics. REPLACE deletes the parent row first,
     * which can cascade-delete provider models, keys, entitlements, and related records.
     */
    @Transaction
    suspend fun upsertProvider(provider: AiProviderEntity) {
        if (getProviderById(provider.id) == null) {
            insertIfAbsent(provider)
        } else {
            updateProvider(provider)
        }
    }

    @Update
    suspend fun updateProvider(provider: AiProviderEntity)

    @Delete
    suspend fun deleteProvider(provider: AiProviderEntity)
}

@Dao
interface AiApiKeyDao {
    @Query("SELECT * FROM ai_api_keys ORDER BY createdAt DESC")
    fun observeAllKeys(): Flow<List<AiApiKeyEntity>>

    @Query("SELECT * FROM ai_api_keys WHERE providerId = :providerId ORDER BY createdAt DESC")
    suspend fun getKeysForProvider(providerId: String): List<AiApiKeyEntity>

    @Query("SELECT * FROM ai_api_keys ORDER BY createdAt DESC")
    suspend fun getAllKeysSnapshot(): List<AiApiKeyEntity>

    @Query("SELECT * FROM ai_api_keys WHERE id = :id")
    suspend fun getKeyById(id: String): AiApiKeyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKey(key: AiApiKeyEntity)

    @Update
    suspend fun updateKey(key: AiApiKeyEntity)

    @Delete
    suspend fun deleteKey(key: AiApiKeyEntity)
}

@Dao
interface AiModelDao {
    @Query("SELECT * FROM ai_models ORDER BY isDefault DESC, displayName ASC")
    fun observeAllModels(): Flow<List<AiModelEntity>>

    @Query("SELECT * FROM ai_models WHERE providerId = :providerId ORDER BY isDefault DESC, displayName ASC")
    suspend fun getModelsForProvider(providerId: String): List<AiModelEntity>

    @Query("SELECT * FROM ai_models ORDER BY isDefault DESC, displayName ASC")
    suspend fun getAllModelsSnapshot(): List<AiModelEntity>

    @Query("SELECT * FROM ai_models WHERE providerId = :providerId AND modelId = :modelId LIMIT 1")
    suspend fun findByProviderAndModelId(providerId: String, modelId: String): AiModelEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertModelIfAbsent(model: AiModelEntity): Long

    @Update
    suspend fun updateModel(model: AiModelEntity)

    @Query("UPDATE ai_models SET isDefault = 0 WHERE providerId = :providerId")
    suspend fun clearDefaultForProvider(providerId: String)

    @Query(
        "DELETE FROM ai_models WHERE isDiscovered = 0 AND accountAccessStatus != 'MANUAL' " +
            "AND providerId IN (SELECT id FROM ai_providers WHERE isBuiltIn = 1) " +
            "AND successCount = 0 AND failureCount = 0 AND paidSpentUsd = 0.0"
    )
    suspend fun purgeUnusedSeededBuiltInModels()

    @Delete
    suspend fun deleteModel(model: AiModelEntity)
}

@Dao
interface AiEntitlementDao {
    @Query("SELECT * FROM ai_entitlements ORDER BY updatedAt DESC")
    fun observeAllEntitlements(): Flow<List<AiEntitlementEntity>>

    @Query("SELECT * FROM ai_entitlements WHERE providerId = :providerId ORDER BY updatedAt DESC")
    suspend fun getEntitlementsForProvider(providerId: String): List<AiEntitlementEntity>

    @Query("SELECT * FROM ai_entitlements ORDER BY updatedAt DESC")
    suspend fun getAllEntitlementsSnapshot(): List<AiEntitlementEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEntitlement(entitlement: AiEntitlementEntity): Long

    @Update
    suspend fun updateEntitlement(entitlement: AiEntitlementEntity)

    @Delete
    suspend fun deleteEntitlement(entitlement: AiEntitlementEntity)
}

@Dao
interface AiQuotaUsageDao {
    @Query("SELECT * FROM ai_quota_usage ORDER BY updatedAt DESC")
    fun observeAllQuotaUsage(): Flow<List<AiQuotaUsageEntity>>

    @Query("SELECT * FROM ai_quota_usage ORDER BY updatedAt DESC")
    suspend fun getAllQuotaUsageSnapshot(): List<AiQuotaUsageEntity>

    @Query("SELECT * FROM ai_quota_usage WHERE providerId = :providerId ORDER BY updatedAt DESC")
    suspend fun getQuotaUsageForProvider(providerId: String): List<AiQuotaUsageEntity>

    @Query(
        "SELECT * FROM ai_quota_usage WHERE providerId = :providerId AND keyId = :keyId " +
            "AND modelId = :modelId AND periodKey = :periodKey AND taskType = :taskType LIMIT 1"
    )
    suspend fun findUsageRecord(
        providerId: String,
        keyId: String,
        modelId: String,
        periodKey: String,
        taskType: AiTaskType
    ): AiQuotaUsageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUsage(usage: AiQuotaUsageEntity): Long

    @Query("DELETE FROM ai_quota_usage WHERE providerId = :providerId")
    suspend fun deleteUsageForProvider(providerId: String)
}

@Dao
interface AiChatDao {
    @Query("SELECT * FROM ai_chat_messages ORDER BY createdAt ASC, id ASC")
    fun observeMessages(): Flow<List<AiChatMessageEntity>>

    @Query("SELECT * FROM ai_chat_messages ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun getRecentMessages(limit: Int = 12): List<AiChatMessageEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMessage(message: AiChatMessageEntity): Long

    @Query("DELETE FROM ai_chat_messages")
    suspend fun clearHistory()
}

@Dao
interface OperationalKnowledgeDao {
    @Query("SELECT * FROM operational_knowledge ORDER BY createdAt DESC LIMIT 100")
    fun observeKnowledge(): Flow<List<OperationalKnowledgeEntity>>

    @Query("SELECT * FROM operational_knowledge ORDER BY createdAt DESC LIMIT 100")
    suspend fun getKnowledgeSnapshot(): List<OperationalKnowledgeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: OperationalKnowledgeEntity): Long

    @Update
    suspend fun update(entry: OperationalKnowledgeEntity)

    @Delete
    suspend fun delete(entry: OperationalKnowledgeEntity)

    @Query("DELETE FROM operational_knowledge")
    suspend fun clearAll()
}
