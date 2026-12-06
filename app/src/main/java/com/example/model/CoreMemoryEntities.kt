package com.example.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = 1,
    val name: String = "Dani",
    val language: String = "es",
    val updatedAtMs: Long = System.currentTimeMillis(),
    val explicitSource: String = "default"
)

@Entity(tableName = "world_nodes")
data class WorldNodeEntity(
    @PrimaryKey val normalizedName: String,
    val name: String,
    val type: String = "concept",
    val weight: Float = 1.5f,
    val source: String = "base",
    val summary: String = "",
    val updatedAtMs: Long = 0L
)

@Entity(tableName = "node_tombstones")
data class NodeTombstoneEntity(
    @PrimaryKey val normalizedName: String,
    val originalName: String,
    val deletedAtMs: Long = System.currentTimeMillis(),
    val reason: String = "explicit_delete"
)

@Entity(tableName = "reflection_rules")
data class ReflectionRuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val ruleKey: String,
    val conditionType: String,
    val conditionPattern: String,
    val actionType: String,
    val actionDirective: String,
    val origin: String,
    val createdAtMs: Long = System.currentTimeMillis(),
    val timesApplied: Int = 0,
    val active: Boolean = true
)

@Entity(tableName = "action_receipts")
data class ActionReceiptEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val receiptCode: String,
    val turnId: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val actionType: String,
    val target: String,
    val ok: Boolean,
    val rowsAffected: Int,
    val detail: String
)

@Entity(tableName = "system_counters")
data class SystemCounterEntity(
    @PrimaryKey val id: Int = 1,
    val totalExchanges: Int = 0,
    val totalSessions: Int = 1,
    val lastUpdatedMs: Long = System.currentTimeMillis()
)

@Entity(tableName = "youtube_search_cache")
data class YouTubeCacheEntity(
    @PrimaryKey val cacheKey: String,
    val normalizedQuery: String,
    val platform: String,
    val mediaType: String,
    val videoId: String,
    val title: String,
    val channelTitle: String,
    val watchUrl: String,
    val cachedAtMs: Long = System.currentTimeMillis()
)

