package com.example.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.model.ActionReceiptEntity
import com.example.model.AuditLogEntryEntity
import com.example.model.DeviceApp
import com.example.model.EvolutionProposal
import com.example.model.Message
import com.example.model.NodeTombstoneEntity
import com.example.model.PatchBackupEntity
import com.example.model.PullRequestRecordEntity
import com.example.model.ReflectionRuleEntity
import com.example.model.Reflexion
import com.example.model.SelfEditPolicyStateEntity
import com.example.model.SystemCounterEntity
import com.example.model.UserProfileEntity
import com.example.model.WorldNodeEntity
import com.example.model.YouTubeCacheEntity

@Database(
    entities = [
        Message::class,
        Reflexion::class,
        EvolutionProposal::class,
        DeviceApp::class,
        UserProfileEntity::class,
        WorldNodeEntity::class,
        NodeTombstoneEntity::class,
        ReflectionRuleEntity::class,
        ActionReceiptEntity::class,
        SystemCounterEntity::class,
        AuditLogEntryEntity::class,
        PatchBackupEntity::class,
        SelfEditPolicyStateEntity::class,
        PullRequestRecordEntity::class,
        YouTubeCacheEntity::class
    ],
    version = 11,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun messageDao(): MessageDao
    abstract fun reflexionDao(): ReflexionDao
    abstract fun evolutionProposalDao(): EvolutionProposalDao
    abstract fun deviceAppDao(): DeviceAppDao
    abstract fun userProfileDao(): UserProfileDao
    abstract fun worldGraphDao(): WorldGraphDao
    abstract fun reflectionRuleDao(): ReflectionRuleDao
    abstract fun actionReceiptDao(): ActionReceiptDao
    abstract fun systemCounterDao(): SystemCounterDao
    abstract fun auditLogDao(): AuditLogDao
    abstract fun patchBackupDao(): PatchBackupDao
    abstract fun selfEditPolicyDao(): SelfEditPolicyDao
    abstract fun pullRequestDao(): PullRequestDao
    abstract fun youtubeCacheDao(): YouTubeCacheDao

    companion object {
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS user_profile (
                        id INTEGER NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        language TEXT NOT NULL,
                        updatedAtMs INTEGER NOT NULL,
                        explicitSource TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO user_profile (id, name, language, updatedAtMs, explicitSource)
                    VALUES (1, 'Dani', 'es', ${System.currentTimeMillis()}, 'default')
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS world_nodes (
                        normalizedName TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        type TEXT NOT NULL,
                        weight REAL NOT NULL,
                        source TEXT NOT NULL,
                        summary TEXT NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS node_tombstones (
                        normalizedName TEXT NOT NULL PRIMARY KEY,
                        originalName TEXT NOT NULL,
                        deletedAtMs INTEGER NOT NULL,
                        reason TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS reflection_rules (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        ruleKey TEXT NOT NULL,
                        conditionType TEXT NOT NULL,
                        conditionPattern TEXT NOT NULL,
                        actionType TEXT NOT NULL,
                        actionDirective TEXT NOT NULL,
                        origin TEXT NOT NULL,
                        createdAtMs INTEGER NOT NULL,
                        timesApplied INTEGER NOT NULL,
                        active INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS action_receipts (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        receiptCode TEXT NOT NULL,
                        turnId TEXT NOT NULL,
                        timestampMs INTEGER NOT NULL,
                        actionType TEXT NOT NULL,
                        target TEXT NOT NULL,
                        ok INTEGER NOT NULL,
                        rowsAffected INTEGER NOT NULL,
                        detail TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS system_counters (
                        id INTEGER NOT NULL PRIMARY KEY,
                        totalExchanges INTEGER NOT NULL,
                        totalSessions INTEGER NOT NULL,
                        lastUpdatedMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO system_counters (id, totalExchanges, totalSessions, lastUpdatedMs)
                    VALUES (1, 0, 1, ${System.currentTimeMillis()})
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN targetFile TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN diffText TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN diffSha256 TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN proposedContent TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN requiresRecompile INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN associatedTestsJson TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN lastTestSummary TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN approvedDiffSha256 TEXT")
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN approvedAtMs INTEGER")
                db.execSQL("ALTER TABLE evolution_proposals ADD COLUMN appliedAtMs INTEGER")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS audit_log (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        seq INTEGER NOT NULL,
                        timestampMs INTEGER NOT NULL,
                        eventType TEXT NOT NULL,
                        proposalId INTEGER,
                        targetFile TEXT NOT NULL,
                        actor TEXT NOT NULL,
                        detail TEXT NOT NULL,
                        previousHash TEXT NOT NULL,
                        entryHash TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS patch_backups (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        proposalId INTEGER NOT NULL,
                        targetFile TEXT NOT NULL,
                        versionNumber INTEGER NOT NULL,
                        backupFilePath TEXT NOT NULL,
                        previousContentSha256 TEXT NOT NULL,
                        createdAtMs INTEGER NOT NULL,
                        isStable INTEGER NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS self_edit_policy (
                        id INTEGER NOT NULL PRIMARY KEY,
                        selfEditEnabled INTEGER NOT NULL,
                        emergencyStopActive INTEGER NOT NULL,
                        maxChangesPerDay INTEGER NOT NULL,
                        coreTampered INTEGER NOT NULL,
                        coreTamperDetail TEXT NOT NULL,
                        bootFailuresSinceChange INTEGER NOT NULL,
                        pendingStabilityProposalId INTEGER,
                        lastAppliedAtMs INTEGER NOT NULL,
                        appliedTodayCount INTEGER NOT NULL,
                        appliedDayKey TEXT NOT NULL
                    )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    INSERT OR IGNORE INTO self_edit_policy (
                        id, selfEditEnabled, emergencyStopActive, maxChangesPerDay,
                        coreTampered, coreTamperDetail, bootFailuresSinceChange,
                        pendingStabilityProposalId, lastAppliedAtMs, appliedTodayCount, appliedDayKey
                    ) VALUES (1, 0, 0, 3, 0, '', 0, NULL, 0, 0, '')
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE self_edit_policy ADD COLUMN maxPrsPerDay INTEGER NOT NULL DEFAULT 2")
                db.execSQL("ALTER TABLE self_edit_policy ADD COLUMN prsOpenedTodayCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE self_edit_policy ADD COLUMN prDayKey TEXT NOT NULL DEFAULT ''")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS github_pull_requests (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        proposalId INTEGER NOT NULL,
                        repoOwner TEXT NOT NULL,
                        repoName TEXT NOT NULL,
                        baseBranch TEXT NOT NULL,
                        headBranch TEXT NOT NULL,
                        targetFile TEXT NOT NULL,
                        prNumber INTEGER NOT NULL,
                        prUrl TEXT NOT NULL,
                        headSha TEXT NOT NULL,
                        status TEXT NOT NULL,
                        ciSummary TEXT NOT NULL,
                        lastFailureLog TEXT NOT NULL,
                        fixAttempts INTEGER NOT NULL,
                        maxFixAttempts INTEGER NOT NULL,
                        touchesImmutableCore INTEGER NOT NULL,
                        createdAtMs INTEGER NOT NULL,
                        updatedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS youtube_search_cache (
                        cacheKey TEXT NOT NULL PRIMARY KEY,
                        normalizedQuery TEXT NOT NULL,
                        platform TEXT NOT NULL,
                        mediaType TEXT NOT NULL,
                        videoId TEXT NOT NULL,
                        title TEXT NOT NULL,
                        channelTitle TEXT NOT NULL,
                        watchUrl TEXT NOT NULL,
                        cachedAtMs INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "aether_db_v4"
                )
                    .addMigrations(MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
                    .fallbackToDestructiveMigration(true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
