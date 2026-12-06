package com.example.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import com.example.model.ActionReceiptEntity
import com.example.model.NodeTombstoneEntity
import com.example.model.ReflectionRuleEntity
import com.example.model.SystemCounterEntity
import com.example.model.UserProfileEntity
import com.example.model.WorldNodeEntity
import com.example.model.YouTubeCacheEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserProfileDao {
    @Query("SELECT * FROM user_profile WHERE id = 1")
    fun getProfileFlow(): Flow<UserProfileEntity?>

    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun getProfileSync(): UserProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfileEntity)
}

@Dao
interface WorldGraphDao {
    @Query("SELECT * FROM world_nodes ORDER BY weight DESC")
    fun getAllNodesFlow(): Flow<List<WorldNodeEntity>>

    @Query("SELECT * FROM world_nodes ORDER BY weight DESC")
    suspend fun getAllNodesSync(): List<WorldNodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNode(node: WorldNodeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNodes(nodes: List<WorldNodeEntity>)

    @Query("DELETE FROM world_nodes WHERE normalizedName = :normalizedName")
    suspend fun deleteNodeByKey(normalizedName: String): Int

    @Query("DELETE FROM world_nodes")
    suspend fun clearAllNodes(): Int

    @Query("SELECT * FROM node_tombstones ORDER BY deletedAtMs DESC")
    suspend fun getAllTombstonesSync(): List<NodeTombstoneEntity>

    @Query("SELECT COUNT(*) FROM node_tombstones WHERE normalizedName = :normalizedName")
    suspend fun countTombstone(normalizedName: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTombstone(tombstone: NodeTombstoneEntity)

    @Query("DELETE FROM node_tombstones WHERE normalizedName = :normalizedName")
    suspend fun removeTombstone(normalizedName: String)
}

@Dao
interface ReflectionRuleDao {
    @Query("SELECT * FROM reflection_rules WHERE active = 1 ORDER BY createdAtMs DESC, id DESC")
    fun getActiveRulesFlow(): Flow<List<ReflectionRuleEntity>>

    @Query("SELECT * FROM reflection_rules WHERE active = 1 ORDER BY createdAtMs DESC, id DESC")
    suspend fun getActiveRulesSync(): List<ReflectionRuleEntity>

    @Query("SELECT * FROM reflection_rules WHERE ruleKey = :ruleKey LIMIT 1")
    suspend fun getByRuleKey(ruleKey: String): ReflectionRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateRule(rule: ReflectionRuleEntity): Long

    @Query("UPDATE reflection_rules SET timesApplied = timesApplied + 1 WHERE id = :ruleId")
    suspend fun incrementAppliedCount(ruleId: Int)
}

@Dao
interface ActionReceiptDao {
    @Query("SELECT * FROM action_receipts ORDER BY timestampMs DESC, id DESC LIMIT 150")
    fun getRecentReceiptsFlow(): Flow<List<ActionReceiptEntity>>

    @Query("SELECT * FROM action_receipts ORDER BY timestampMs DESC, id DESC LIMIT 150")
    suspend fun getRecentReceiptsSync(): List<ActionReceiptEntity>

    @Query("SELECT * FROM action_receipts WHERE turnId = :turnId ORDER BY id ASC")
    suspend fun getReceiptsForTurnSync(turnId: String): List<ActionReceiptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReceipt(receipt: ActionReceiptEntity): Long
}

@Dao
interface SystemCounterDao {
    @Query("SELECT * FROM system_counters WHERE id = 1")
    fun getCounterFlow(): Flow<SystemCounterEntity?>

    @Query("SELECT * FROM system_counters WHERE id = 1")
    suspend fun getCounterSync(): SystemCounterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCounter(counter: SystemCounterEntity)

    @Transaction
    suspend fun incrementExchangesMonotonic(delta: Int = 1): SystemCounterEntity {
        val current = getCounterSync() ?: SystemCounterEntity(id = 1, totalExchanges = 0, totalSessions = 1)
        val next = current.copy(
            totalExchanges = maxOf(current.totalExchanges, current.totalExchanges + delta.coerceAtLeast(0)),
            lastUpdatedMs = System.currentTimeMillis()
        )
        upsertCounter(next)
        return next
    }

    @Transaction
    suspend fun incrementSessionsMonotonic(): SystemCounterEntity {
        val current = getCounterSync() ?: SystemCounterEntity(id = 1, totalExchanges = 0, totalSessions = 0)
        val next = current.copy(
            totalSessions = current.totalSessions + 1,
            lastUpdatedMs = System.currentTimeMillis()
        )
        upsertCounter(next)
        return next
    }
}

@Dao
interface YouTubeCacheDao {
    @Query("SELECT * FROM youtube_search_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getByKey(cacheKey: String): YouTubeCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: YouTubeCacheEntity)

    @Query("DELETE FROM youtube_search_cache WHERE cachedAtMs < :minTimestampMs")
    suspend fun pruneExpired(minTimestampMs: Long): Int

    @Query("DELETE FROM youtube_search_cache")
    suspend fun clearAll(): Int
}

