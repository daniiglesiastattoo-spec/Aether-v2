package com.example.model

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "audit_log")
data class AuditLogEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val seq: Long,
    val timestampMs: Long,
    val eventType: String,
    val proposalId: Int?,
    val targetFile: String,
    val actor: String,
    val detail: String,
    val previousHash: String,
    val entryHash: String
)

@Entity(tableName = "patch_backups")
data class PatchBackupEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val proposalId: Int,
    val targetFile: String,
    val versionNumber: Int,
    val backupFilePath: String,
    val previousContentSha256: String,
    val createdAtMs: Long,
    val isStable: Boolean = false
)

@Entity(tableName = "self_edit_policy")
data class SelfEditPolicyStateEntity(
    @PrimaryKey val id: Int = 1,
    val selfEditEnabled: Boolean = false,
    val emergencyStopActive: Boolean = false,
    val maxChangesPerDay: Int = 3,
    val coreTampered: Boolean = false,
    val coreTamperDetail: String = "",
    val bootFailuresSinceChange: Int = 0,
    val pendingStabilityProposalId: Int? = null,
    val lastAppliedAtMs: Long = 0L,
    val appliedTodayCount: Int = 0,
    val appliedDayKey: String = "",
    val maxPrsPerDay: Int = 2,
    val prsOpenedTodayCount: Int = 0,
    val prDayKey: String = ""
)

object PrStatus {
    const val OPEN = "OPEN"
    const val CI_PENDING = "CI_PENDING"
    const val CI_PASSED = "CI_PASSED"
    const val CI_FAILED = "CI_FAILED"
    const val MERGED = "MERGED"
    const val CLOSED = "CLOSED"
    const val STOPPED_MAX_RETRIES = "STOPPED_MAX_RETRIES"
    const val ERROR = "ERROR"
}

@Entity(tableName = "github_pull_requests")
data class PullRequestRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val proposalId: Int,
    val repoOwner: String,
    val repoName: String,
    val baseBranch: String,
    val headBranch: String,
    val targetFile: String,
    val prNumber: Int,
    val prUrl: String,
    val headSha: String,
    val status: String,
    val ciSummary: String = "",
    val lastFailureLog: String = "",
    val fixAttempts: Int = 0,
    val maxFixAttempts: Int = 3,
    val touchesImmutableCore: Boolean = false,
    val createdAtMs: Long,
    val updatedAtMs: Long
)

data class GitHubTokenMetadata(
    val configured: Boolean,
    val maskedPreview: String = "",
    val expiresAtIso: String = "",
    val storageBackend: String = "AndroidKeystore AES-256-GCM"
)

data class GitHubRepoConfig(
    val owner: String = "DaniIglesias",
    val repo: String = "Aether-v2",
    val baseBranch: String = "main"
)

data class PrPublishResult(
    val success: Boolean,
    val message: String,
    val pullRequest: PullRequestRecordEntity? = null,
    val httpStatusCode: Int? = null
)

data class PrCiPollResult(
    val success: Boolean,
    val message: String,
    val pullRequest: PullRequestRecordEntity? = null
)

data class PrCiFixResult(
    val success: Boolean,
    val stoppedByLimit: Boolean = false,
    val message: String,
    val pullRequest: PullRequestRecordEntity? = null
)

data class CoreIntegrityResult(
    val valid: Boolean,
    val checkedAtMs: Long,
    val summary: String,
    val mismatchedItems: List<String> = emptyList()
)

data class AuditChainVerification(
    val valid: Boolean,
    val totalEntries: Int,
    val brokenAtSeq: Long? = null,
    val reason: String = "Cadena de hashes íntegra."
)

data class PreValidationResult(
    val passed: Boolean,
    val allowlistOk: Boolean,
    val securityOk: Boolean,
    val syntaxOk: Boolean,
    val testsPassed: Int,
    val testsTotal: Int,
    val baselineTimeMs: Double,
    val candidateTimeMs: Double,
    val summary: String
)

data class PostCheckResult(
    val passed: Boolean,
    val summary: String
)

data class PatchApplyOutcome(
    val success: Boolean,
    val finalProposalState: String,
    val rolledBack: Boolean,
    val message: String,
    val backupId: Int? = null,
    val validationResult: PreValidationResult? = null
)
