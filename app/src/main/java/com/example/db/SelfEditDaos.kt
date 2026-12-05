package com.example.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.model.AuditLogEntryEntity
import com.example.model.PatchBackupEntity
import com.example.model.PullRequestRecordEntity
import com.example.model.SelfEditPolicyStateEntity
import kotlinx.coroutines.flow.Flow

/**
 * DAO estrictamente append-only para el registro de auditoría encadenado.
 * No expone métodos UPDATE ni DELETE para reforzar la trazabilidad.
 */
@Dao
interface AuditLogDao {
    @Query("SELECT * FROM audit_log ORDER BY seq DESC")
    fun getAllEntriesDescFlow(): Flow<List<AuditLogEntryEntity>>

    @Query("SELECT * FROM audit_log ORDER BY seq ASC")
    suspend fun getAllEntriesAscSync(): List<AuditLogEntryEntity>

    @Query("SELECT * FROM audit_log ORDER BY seq DESC LIMIT 1")
    suspend fun getLatestEntrySync(): AuditLogEntryEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun appendEntry(entry: AuditLogEntryEntity): Long
}

@Dao
interface PatchBackupDao {
    @Query("SELECT * FROM patch_backups ORDER BY id DESC")
    fun getAllBackupsFlow(): Flow<List<PatchBackupEntity>>

    @Query("SELECT * FROM patch_backups ORDER BY id DESC")
    suspend fun getAllBackupsSync(): List<PatchBackupEntity>

    @Query("SELECT * FROM patch_backups WHERE id = :id LIMIT 1")
    suspend fun getBackupById(id: Int): PatchBackupEntity?

    @Query("SELECT * FROM patch_backups WHERE isStable = 1 ORDER BY id DESC LIMIT 1")
    suspend fun getLatestStableBackupSync(): PatchBackupEntity?

    @Query("SELECT * FROM patch_backups WHERE targetFile = :targetFile ORDER BY versionNumber DESC LIMIT 1")
    suspend fun getLatestBackupForFileSync(targetFile: String): PatchBackupEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBackup(backup: PatchBackupEntity): Long

    @Query("UPDATE patch_backups SET isStable = :isStable WHERE id = :id")
    suspend fun markStable(id: Int, isStable: Boolean)

    @Query("DELETE FROM patch_backups WHERE id NOT IN (SELECT id FROM patch_backups ORDER BY id DESC LIMIT :keepCount)")
    suspend fun pruneOlderThan(keepCount: Int = 10)
}

@Dao
interface SelfEditPolicyDao {
    @Query("SELECT * FROM self_edit_policy WHERE id = 1")
    fun getPolicyFlow(): Flow<SelfEditPolicyStateEntity?>

    @Query("SELECT * FROM self_edit_policy WHERE id = 1")
    suspend fun getPolicySync(): SelfEditPolicyStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPolicy(policy: SelfEditPolicyStateEntity)
}

@Dao
interface PullRequestDao {
    @Query("SELECT * FROM github_pull_requests ORDER BY updatedAtMs DESC, id DESC")
    fun getAllPrsFlow(): Flow<List<PullRequestRecordEntity>>

    @Query("SELECT * FROM github_pull_requests ORDER BY updatedAtMs DESC, id DESC")
    suspend fun getAllPrsSync(): List<PullRequestRecordEntity>

    @Query("SELECT * FROM github_pull_requests WHERE id = :id LIMIT 1")
    suspend fun getPrById(id: Int): PullRequestRecordEntity?

    @Query("SELECT * FROM github_pull_requests WHERE proposalId = :proposalId ORDER BY id DESC LIMIT 1")
    suspend fun getPrByProposalId(proposalId: Int): PullRequestRecordEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPr(record: PullRequestRecordEntity): Long
}
