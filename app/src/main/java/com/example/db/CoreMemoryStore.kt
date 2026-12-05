package com.example.db

import com.example.model.ActionReceiptEntity
import com.example.model.NodeTombstoneEntity
import com.example.model.ReflectionRuleEntity
import com.example.model.SystemCounterEntity
import com.example.model.UserProfileEntity
import com.example.model.WorldNodeEntity
import java.text.Normalizer
import java.util.concurrent.atomic.AtomicInteger

fun normalizeMemoryKey(raw: String): String {
    val noAccents = Normalizer.normalize(raw.trim().lowercase(), Normalizer.Form.NFD)
        .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    return noAccents
        .replace(Regex("\\s*\\([^)]*\\)"), "")
        .replace(Regex("[^a-z0-9\\s_-]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}

interface CoreMemoryStore {
    suspend fun getProfile(): UserProfileEntity
    suspend fun saveProfile(profile: UserProfileEntity)

    suspend fun getWorldNodes(): List<WorldNodeEntity>
    suspend fun replaceWorldNodes(nodes: List<WorldNodeEntity>)
    suspend fun deleteWorldNodesMatching(term: String): List<WorldNodeEntity>

    suspend fun addTombstone(tombstone: NodeTombstoneEntity)
    suspend fun isTombstoned(termOrKey: String): Boolean
    suspend fun getAllTombstones(): List<NodeTombstoneEntity>

    suspend fun getActiveRules(): List<ReflectionRuleEntity>
    suspend fun upsertRule(rule: ReflectionRuleEntity): ReflectionRuleEntity
    suspend fun incrementRuleApplied(ruleId: Int)

    suspend fun insertReceipt(receipt: ActionReceiptEntity): ActionReceiptEntity
    suspend fun getReceipts(): List<ActionReceiptEntity>
    suspend fun getReceiptsForTurn(turnId: String): List<ActionReceiptEntity>

    suspend fun getCounter(): SystemCounterEntity
    suspend fun incrementExchangesMonotonic(delta: Int = 1): SystemCounterEntity
    suspend fun incrementSessionsMonotonic(): SystemCounterEntity
}

class RoomCoreMemoryStore(private val db: AppDatabase) : CoreMemoryStore {

    override suspend fun getProfile(): UserProfileEntity {
        val existing = db.userProfileDao().getProfileSync()
        if (existing != null && existing.name.isNotBlank()) return existing
        val defaultProfile = UserProfileEntity(id = 1, name = "Dani", language = "es", explicitSource = "default")
        db.userProfileDao().upsertProfile(defaultProfile)
        return defaultProfile
    }

    override suspend fun saveProfile(profile: UserProfileEntity) {
        db.userProfileDao().upsertProfile(profile.copy(id = 1))
    }

    override suspend fun getWorldNodes(): List<WorldNodeEntity> {
        return db.worldGraphDao().getAllNodesSync()
    }

    override suspend fun replaceWorldNodes(nodes: List<WorldNodeEntity>) {
        db.worldGraphDao().clearAllNodes()
        if (nodes.isNotEmpty()) {
            db.worldGraphDao().upsertNodes(nodes)
        }
    }

    override suspend fun deleteWorldNodesMatching(term: String): List<WorldNodeEntity> {
        val targetKey = normalizeMemoryKey(term)
        if (targetKey.isBlank()) return emptyList()
        val all = db.worldGraphDao().getAllNodesSync()
        val matches = all.filter { node ->
            val nodeKey = normalizeMemoryKey(node.name)
            val pkKey = normalizeMemoryKey(node.normalizedName)
            nodeKey == targetKey || pkKey == targetKey ||
                nodeKey.split(" ").any { it == targetKey }
        }
        matches.forEach { db.worldGraphDao().deleteNodeByKey(it.normalizedName) }
        return matches
    }

    override suspend fun addTombstone(tombstone: NodeTombstoneEntity) {
        db.worldGraphDao().insertTombstone(
            tombstone.copy(normalizedName = normalizeMemoryKey(tombstone.normalizedName))
        )
    }

    override suspend fun isTombstoned(termOrKey: String): Boolean {
        val key = normalizeMemoryKey(termOrKey)
        if (key.isBlank()) return false
        if (db.worldGraphDao().countTombstone(key) > 0) return true
        val all = db.worldGraphDao().getAllTombstonesSync()
        return all.any { t ->
            val tk = normalizeMemoryKey(t.normalizedName)
            tk == key || (tk.length >= 4 && key.split(" ").contains(tk))
        }
    }

    override suspend fun getAllTombstones(): List<NodeTombstoneEntity> {
        return db.worldGraphDao().getAllTombstonesSync()
    }

    override suspend fun getActiveRules(): List<ReflectionRuleEntity> {
        return db.reflectionRuleDao().getActiveRulesSync()
    }

    override suspend fun upsertRule(rule: ReflectionRuleEntity): ReflectionRuleEntity {
        val existing = db.reflectionRuleDao().getByRuleKey(rule.ruleKey)
        return if (existing != null) {
            val updated = existing.copy(
                conditionType = rule.conditionType,
                conditionPattern = rule.conditionPattern,
                actionType = rule.actionType,
                actionDirective = rule.actionDirective,
                origin = rule.origin,
                active = true
            )
            db.reflectionRuleDao().insertOrUpdateRule(updated)
            updated
        } else {
            val insertedId = db.reflectionRuleDao().insertOrUpdateRule(rule).toInt()
            rule.copy(id = insertedId)
        }
    }

    override suspend fun incrementRuleApplied(ruleId: Int) {
        if (ruleId > 0) {
            db.reflectionRuleDao().incrementAppliedCount(ruleId)
        }
    }

    override suspend fun insertReceipt(receipt: ActionReceiptEntity): ActionReceiptEntity {
        val id = db.actionReceiptDao().insertReceipt(receipt).toInt()
        return receipt.copy(id = id)
    }

    override suspend fun getReceipts(): List<ActionReceiptEntity> {
        return db.actionReceiptDao().getRecentReceiptsSync()
    }

    override suspend fun getReceiptsForTurn(turnId: String): List<ActionReceiptEntity> {
        return db.actionReceiptDao().getReceiptsForTurnSync(turnId)
    }

    override suspend fun getCounter(): SystemCounterEntity {
        return db.systemCounterDao().getCounterSync() ?: SystemCounterEntity(id = 1, totalExchanges = 0, totalSessions = 1).also {
            db.systemCounterDao().upsertCounter(it)
        }
    }

    override suspend fun incrementExchangesMonotonic(delta: Int): SystemCounterEntity {
        return db.systemCounterDao().incrementExchangesMonotonic(delta)
    }

    override suspend fun incrementSessionsMonotonic(): SystemCounterEntity {
        return db.systemCounterDao().incrementSessionsMonotonic()
    }
}

/**
 * Implementación pura JVM sin dependencias Android para tests unitarios deterministas (T1-T8).
 */
class InMemoryCoreMemoryStore(
    initialProfile: UserProfileEntity = UserProfileEntity(id = 1, name = "Dani", language = "es", explicitSource = "default")
) : CoreMemoryStore {

    private var profile: UserProfileEntity = initialProfile
    private val nodes = linkedMapOf<String, WorldNodeEntity>()
    private val tombstones = linkedMapOf<String, NodeTombstoneEntity>()
    private val rules = linkedMapOf<String, ReflectionRuleEntity>()
    private val receipts = mutableListOf<ActionReceiptEntity>()
    private var counter = SystemCounterEntity(id = 1, totalExchanges = 0, totalSessions = 1)
    private val ruleIdSeq = AtomicInteger(1)
    private val receiptIdSeq = AtomicInteger(1)

    override suspend fun getProfile(): UserProfileEntity = profile

    override suspend fun saveProfile(profile: UserProfileEntity) {
        this.profile = profile.copy(id = 1)
    }

    override suspend fun getWorldNodes(): List<WorldNodeEntity> {
        return nodes.values.sortedByDescending { it.weight }
    }

    override suspend fun replaceWorldNodes(nodes: List<WorldNodeEntity>) {
        this.nodes.clear()
        nodes.forEach { this.nodes[it.normalizedName] = it }
    }

    override suspend fun deleteWorldNodesMatching(term: String): List<WorldNodeEntity> {
        val targetKey = normalizeMemoryKey(term)
        if (targetKey.isBlank()) return emptyList()
        val matches = nodes.values.filter { node ->
            val nodeKey = normalizeMemoryKey(node.name)
            val pkKey = normalizeMemoryKey(node.normalizedName)
            nodeKey == targetKey || pkKey == targetKey ||
                nodeKey.split(" ").any { it == targetKey }
        }
        matches.forEach { nodes.remove(it.normalizedName) }
        return matches
    }

    override suspend fun addTombstone(tombstone: NodeTombstoneEntity) {
        val key = normalizeMemoryKey(tombstone.normalizedName)
        tombstones[key] = tombstone.copy(normalizedName = key)
    }

    override suspend fun isTombstoned(termOrKey: String): Boolean {
        val key = normalizeMemoryKey(termOrKey)
        if (key.isBlank()) return false
        if (tombstones.containsKey(key)) return true
        return tombstones.keys.any { tk -> tk == key || (tk.length >= 4 && key.split(" ").contains(tk)) }
    }

    override suspend fun getAllTombstones(): List<NodeTombstoneEntity> {
        return tombstones.values.sortedByDescending { it.deletedAtMs }
    }

    override suspend fun getActiveRules(): List<ReflectionRuleEntity> {
        return rules.values.filter { it.active }.sortedByDescending { it.createdAtMs }
    }

    override suspend fun upsertRule(rule: ReflectionRuleEntity): ReflectionRuleEntity {
        val existing = rules[rule.ruleKey]
        val saved = if (existing != null) {
            existing.copy(
                conditionType = rule.conditionType,
                conditionPattern = rule.conditionPattern,
                actionType = rule.actionType,
                actionDirective = rule.actionDirective,
                origin = rule.origin,
                active = true
            )
        } else {
            rule.copy(id = ruleIdSeq.getAndIncrement())
        }
        rules[saved.ruleKey] = saved
        return saved
    }

    override suspend fun incrementRuleApplied(ruleId: Int) {
        val entry = rules.entries.firstOrNull { it.value.id == ruleId } ?: return
        rules[entry.key] = entry.value.copy(timesApplied = entry.value.timesApplied + 1)
    }

    override suspend fun insertReceipt(receipt: ActionReceiptEntity): ActionReceiptEntity {
        val saved = receipt.copy(id = receiptIdSeq.getAndIncrement())
        receipts.add(0, saved)
        return saved
    }

    override suspend fun getReceipts(): List<ActionReceiptEntity> = receipts.toList()

    override suspend fun getReceiptsForTurn(turnId: String): List<ActionReceiptEntity> {
        return receipts.filter { it.turnId == turnId }.reversed()
    }

    override suspend fun getCounter(): SystemCounterEntity = counter

    override suspend fun incrementExchangesMonotonic(delta: Int): SystemCounterEntity {
        counter = counter.copy(
            totalExchanges = maxOf(counter.totalExchanges, counter.totalExchanges + delta.coerceAtLeast(0)),
            lastUpdatedMs = System.currentTimeMillis()
        )
        return counter
    }

    override suspend fun incrementSessionsMonotonic(): SystemCounterEntity {
        counter = counter.copy(
            totalSessions = counter.totalSessions + 1,
            lastUpdatedMs = System.currentTimeMillis()
        )
        return counter
    }
}
