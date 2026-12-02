package com.gyama.app.data.local.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.gyama.app.data.local.entity.AiApiKeyEntity
import com.gyama.app.data.local.entity.AiChatMessageEntity
import com.gyama.app.data.local.entity.AiModelEntity
import com.gyama.app.data.local.entity.AiProviderEntity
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProvider(provider: AiProviderEntity)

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

    @Delete
    suspend fun deleteModel(model: AiModelEntity)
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

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entry: OperationalKnowledgeEntity): Long

    @Update
    suspend fun update(entry: OperationalKnowledgeEntity)

    @Delete
    suspend fun delete(entry: OperationalKnowledgeEntity)

    @Query("DELETE FROM operational_knowledge")
    suspend fun clearAll()
}
