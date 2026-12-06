package com.gyama.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.gyama.app.data.local.entity.FounderApprovalEntity
import com.gyama.app.data.local.entity.ProjectMemoryEntity
import com.gyama.app.data.local.entity.ResourceRegisterEntity
import com.gyama.app.data.local.entity.SelfAuditReportEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface FounderApprovalDao {
    @Query("SELECT * FROM founder_approvals ORDER BY createdAt DESC LIMIT 100")
    fun observeAllApprovals(): Flow<List<FounderApprovalEntity>>

    @Query("SELECT * FROM founder_approvals WHERE projectId = :projectId ORDER BY createdAt DESC")
    suspend fun getApprovalsForProject(projectId: Long): List<FounderApprovalEntity>

    @Query("SELECT * FROM founder_approvals WHERE projectId = :projectId AND status = 'PENDING' ORDER BY createdAt DESC LIMIT 1")
    suspend fun getPendingApprovalForProject(projectId: Long): FounderApprovalEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(approval: FounderApprovalEntity): Long

    @Update
    suspend fun update(approval: FounderApprovalEntity)
}

@Dao
interface ResourceRegisterDao {
    @Query("SELECT * FROM resource_registers ORDER BY category ASC, providerName ASC")
    fun observeAllResources(): Flow<List<ResourceRegisterEntity>>

    @Query("SELECT * FROM resource_registers ORDER BY category ASC, providerName ASC")
    suspend fun getAllResourcesSnapshot(): List<ResourceRegisterEntity>

    @Query("SELECT * FROM resource_registers WHERE id = :id LIMIT 1")
    suspend fun getResourceById(id: String): ResourceRegisterEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(resource: ResourceRegisterEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(resource: ResourceRegisterEntity)

    // ---- Batch 2B custom (user-added) resource CRUD ----
    @Query("SELECT * FROM resource_registers WHERE isCustom = 1 ORDER BY providerName ASC")
    fun observeCustomResources(): Flow<List<ResourceRegisterEntity>>

    @Query("SELECT * FROM resource_registers WHERE id = :id AND isCustom = 1 LIMIT 1")
    suspend fun getCustomResourceById(id: String): ResourceRegisterEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCustomResource(resource: ResourceRegisterEntity): Long

    @Update
    suspend fun updateCustomResource(resource: ResourceRegisterEntity)

    @Query("DELETE FROM resource_registers WHERE id = :id AND isCustom = 1")
    suspend fun deleteCustomResource(id: String): Int

    @Query("SELECT * FROM resource_registers WHERE state = :state")
    suspend fun getResourcesByState(state: String): List<ResourceRegisterEntity>
}

@Dao
interface ProjectMemoryDao {
    @Query("SELECT * FROM project_memories ORDER BY createdAt DESC")
    fun observeAllMemories(): Flow<List<ProjectMemoryEntity>>

    @Query("SELECT * FROM project_memories WHERE projectId = :projectId LIMIT 1")
    suspend fun getMemoryForProject(projectId: Long): ProjectMemoryEntity?

    @Query("SELECT * FROM project_memories ORDER BY createdAt DESC")
    suspend fun getAllMemoriesSnapshot(): List<ProjectMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(memory: ProjectMemoryEntity): Long
}

@Dao
interface SelfAuditReportDao {
    @Query("SELECT * FROM self_audit_reports ORDER BY createdAt DESC LIMIT 20")
    fun observeReports(): Flow<List<SelfAuditReportEntity>>

    @Query("SELECT * FROM self_audit_reports ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatestReport(): SelfAuditReportEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(report: SelfAuditReportEntity): Long
}
