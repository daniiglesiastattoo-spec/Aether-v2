package com.example.db

import com.example.model.AuditLogEntryEntity
import com.example.model.EvolutionProposal
import com.example.model.PatchBackupEntity
import com.example.model.PullRequestRecordEntity
import com.example.model.SelfEditPolicyStateEntity
import java.util.concurrent.atomic.AtomicInteger

interface SelfEditStore {
    suspend fun getAllProposals(): List<EvolutionProposal>
    suspend fun getProposalById(id: Int): EvolutionProposal?
    suspend fun getProposalByHash(hash: String): EvolutionProposal?
    suspend fun insertProposal(proposal: EvolutionProposal): EvolutionProposal?
    suspend fun updateProposal(proposal: EvolutionProposal)

    suspend fun getAllAuditEntriesAsc(): List<AuditLogEntryEntity>
    suspend fun getLatestAuditEntry(): AuditLogEntryEntity?
    suspend fun appendAuditEntry(entry: AuditLogEntryEntity): AuditLogEntryEntity

    suspend fun getAllBackups(): List<PatchBackupEntity>
    suspend fun getBackupById(id: Int): PatchBackupEntity?
    suspend fun getLatestStableBackup(): PatchBackupEntity?
    suspend fun getLatestBackupForFile(targetFile: String): PatchBackupEntity?
    suspend fun insertBackup(backup: PatchBackupEntity, keepCount: Int = 10): PatchBackupEntity
    suspend fun markBackupStable(id: Int, stable: Boolean)

    suspend fun getPolicyState(): SelfEditPolicyStateEntity
    suspend fun savePolicyState(policy: SelfEditPolicyStateEntity)

    suspend fun getAllPullRequests(): List<PullRequestRecordEntity>
    suspend fun getPullRequestById(id: Int): PullRequestRecordEntity?
    suspend fun getPullRequestByProposalId(proposalId: Int): PullRequestRecordEntity?
    suspend fun savePullRequest(record: PullRequestRecordEntity): PullRequestRecordEntity
}

class RoomSelfEditStore(private val db: AppDatabase) : SelfEditStore {
    override suspend fun getAllProposals(): List<EvolutionProposal> =
        db.evolutionProposalDao().getAllProposalsSync()

    override suspend fun getProposalById(id: Int): EvolutionProposal? =
        db.evolutionProposalDao().getProposalById(id)

    override suspend fun getProposalByHash(hash: String): EvolutionProposal? =
        db.evolutionProposalDao().getProposalByHash(hash)

    override suspend fun insertProposal(proposal: EvolutionProposal): EvolutionProposal? {
        val existing = db.evolutionProposalDao().getProposalByHash(proposal.hash)
        if (existing != null) return null
        val rowId = db.evolutionProposalDao().insertProposal(proposal)
        if (rowId <= 0L) return null
        return proposal.copy(id = rowId.toInt())
    }

    override suspend fun updateProposal(proposal: EvolutionProposal) {
        db.evolutionProposalDao().updateProposal(proposal)
    }

    override suspend fun getAllAuditEntriesAsc(): List<AuditLogEntryEntity> =
        db.auditLogDao().getAllEntriesAscSync()

    override suspend fun getLatestAuditEntry(): AuditLogEntryEntity? =
        db.auditLogDao().getLatestEntrySync()

    override suspend fun appendAuditEntry(entry: AuditLogEntryEntity): AuditLogEntryEntity {
        val rowId = db.auditLogDao().appendEntry(entry)
        return entry.copy(id = rowId.toInt())
    }

    override suspend fun getAllBackups(): List<PatchBackupEntity> =
        db.patchBackupDao().getAllBackupsSync()

    override suspend fun getBackupById(id: Int): PatchBackupEntity? =
        db.patchBackupDao().getBackupById(id)

    override suspend fun getLatestStableBackup(): PatchBackupEntity? =
        db.patchBackupDao().getLatestStableBackupSync()

    override suspend fun getLatestBackupForFile(targetFile: String): PatchBackupEntity? =
        db.patchBackupDao().getLatestBackupForFileSync(targetFile)

    override suspend fun insertBackup(backup: PatchBackupEntity, keepCount: Int): PatchBackupEntity {
        val id = db.patchBackupDao().insertBackup(backup).toInt()
        db.patchBackupDao().pruneOlderThan(keepCount)
        return backup.copy(id = id)
    }

    override suspend fun markBackupStable(id: Int, stable: Boolean) {
        db.patchBackupDao().markStable(id, stable)
    }

    override suspend fun getPolicyState(): SelfEditPolicyStateEntity {
        return db.selfEditPolicyDao().getPolicySync() ?: SelfEditPolicyStateEntity().also {
            db.selfEditPolicyDao().upsertPolicy(it)
        }
    }

    override suspend fun savePolicyState(policy: SelfEditPolicyStateEntity) {
        db.selfEditPolicyDao().upsertPolicy(policy.copy(id = 1))
    }

    override suspend fun getAllPullRequests(): List<PullRequestRecordEntity> =
        db.pullRequestDao().getAllPrsSync()

    override suspend fun getPullRequestById(id: Int): PullRequestRecordEntity? =
        db.pullRequestDao().getPrById(id)

    override suspend fun getPullRequestByProposalId(proposalId: Int): PullRequestRecordEntity? =
        db.pullRequestDao().getPrByProposalId(proposalId)

    override suspend fun savePullRequest(record: PullRequestRecordEntity): PullRequestRecordEntity {
        val rowId = db.pullRequestDao().upsertPr(record)
        val assignedId = if (record.id > 0) record.id else rowId.toInt()
        return record.copy(id = assignedId)
    }
}

/**
 * Store puro en memoria para pruebas unitarias JVM de los 6 criterios de aceptación.
 */
class InMemorySelfEditStore(
    initialPolicy: SelfEditPolicyStateEntity = SelfEditPolicyStateEntity()
) : SelfEditStore {
    private val proposals = mutableListOf<EvolutionProposal>()
    val auditEntriesMutable = mutableListOf<AuditLogEntryEntity>()
    private val backups = mutableListOf<PatchBackupEntity>()
    private var policy = initialPolicy

    private val proposalSeq = AtomicInteger(1)
    private val auditSeq = AtomicInteger(1)
    private val backupSeq = AtomicInteger(1)

    override suspend fun getAllProposals(): List<EvolutionProposal> =
        proposals.sortedByDescending { it.id }

    override suspend fun getProposalById(id: Int): EvolutionProposal? =
        proposals.firstOrNull { it.id == id }

    override suspend fun getProposalByHash(hash: String): EvolutionProposal? =
        proposals.firstOrNull { it.hash == hash }

    override suspend fun insertProposal(proposal: EvolutionProposal): EvolutionProposal? {
        if (proposals.any { it.hash == proposal.hash }) return null
        val saved = proposal.copy(id = if (proposal.id > 0) proposal.id else proposalSeq.getAndIncrement())
        proposals.add(saved)
        return saved
    }

    override suspend fun updateProposal(proposal: EvolutionProposal) {
        val idx = proposals.indexOfFirst { it.id == proposal.id }
        if (idx >= 0) proposals[idx] = proposal
    }

    override suspend fun getAllAuditEntriesAsc(): List<AuditLogEntryEntity> =
        auditEntriesMutable.sortedBy { it.seq }

    override suspend fun getLatestAuditEntry(): AuditLogEntryEntity? =
        auditEntriesMutable.maxByOrNull { it.seq }

    override suspend fun appendAuditEntry(entry: AuditLogEntryEntity): AuditLogEntryEntity {
        val saved = entry.copy(id = auditSeq.getAndIncrement())
        auditEntriesMutable.add(saved)
        return saved
    }

    override suspend fun getAllBackups(): List<PatchBackupEntity> =
        backups.sortedByDescending { it.id }

    override suspend fun getBackupById(id: Int): PatchBackupEntity? =
        backups.firstOrNull { it.id == id }

    override suspend fun getLatestStableBackup(): PatchBackupEntity? =
        backups.filter { it.isStable }.maxByOrNull { it.id }

    override suspend fun getLatestBackupForFile(targetFile: String): PatchBackupEntity? =
        backups.filter { it.targetFile == targetFile }.maxByOrNull { it.versionNumber }

    override suspend fun insertBackup(backup: PatchBackupEntity, keepCount: Int): PatchBackupEntity {
        val saved = backup.copy(id = backupSeq.getAndIncrement())
        backups.add(saved)
        if (backups.size > keepCount) {
            val sorted = backups.sortedByDescending { it.id }.take(keepCount)
            backups.clear()
            backups.addAll(sorted)
        }
        return saved
    }

    override suspend fun markBackupStable(id: Int, stable: Boolean) {
        val idx = backups.indexOfFirst { it.id == id }
        if (idx >= 0) backups[idx] = backups[idx].copy(isStable = stable)
    }

    private val pullRequests = mutableListOf<PullRequestRecordEntity>()
    private val prSeq = AtomicInteger(1)

    override suspend fun getPolicyState(): SelfEditPolicyStateEntity = policy

    override suspend fun savePolicyState(policy: SelfEditPolicyStateEntity) {
        this.policy = policy.copy(id = 1)
    }

    override suspend fun getAllPullRequests(): List<PullRequestRecordEntity> =
        pullRequests.sortedWith(compareByDescending<PullRequestRecordEntity> { it.updatedAtMs }.thenByDescending { it.id })

    override suspend fun getPullRequestById(id: Int): PullRequestRecordEntity? =
        pullRequests.firstOrNull { it.id == id }

    override suspend fun getPullRequestByProposalId(proposalId: Int): PullRequestRecordEntity? =
        pullRequests.filter { it.proposalId == proposalId }.maxByOrNull { it.id }

    override suspend fun savePullRequest(record: PullRequestRecordEntity): PullRequestRecordEntity {
        val saved = if (record.id > 0) {
            val idx = pullRequests.indexOfFirst { it.id == record.id }
            if (idx >= 0) pullRequests[idx] = record else pullRequests.add(record)
            record
        } else {
            val withId = record.copy(id = prSeq.getAndIncrement())
            pullRequests.add(withId)
            withId
        }
        return saved
    }
}
