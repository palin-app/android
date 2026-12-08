package org.persiansms.app.data.sms

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "archive", indices = [Index(value = ["smsDate", "smsId"]), Index(value = ["origin"]), Index(value = ["archivedAt", "smsId"])])
internal data class ArchivedMessage(
    @PrimaryKey val smsId: Long,
    val archivedAt: Long,
    val smsDate: Long? = null,
    @ColumnInfo(defaultValue = "'legacy'") val origin: String = LEGACY,
) {
    companion object {
        const val LEGACY = "legacy"
        const val BUILT_IN = "built_in"
        const val LEARNED = "learned"
        const val MANUAL = "manual"
        const val SENDER_RULE = "sender_rule"
        const val RETAINED = "retained"
    }
}

internal data class ArchivedPosition(val smsId: Long, val smsDate: Long)
internal data class ArchiveListPosition(val smsId: Long, val archivedAt: Long)

@Entity(
    tableName = "archive_read_pending",
    foreignKeys = [ForeignKey(
        entity = ArchivedMessage::class, parentColumns = ["smsId"], childColumns = ["smsId"], onDelete = ForeignKey.CASCADE,
    )],
)
internal data class PendingArchiveRead(@PrimaryKey val smsId: Long, val smsDate: Long)

@Entity(tableName = "retained_spam", indices = [Index(value = ["threadId", "smsDate", "id"]), Index(value = ["pending", "id"])])
internal data class RetainedSpam(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sourceId: Long,
    val threadId: Long,
    val address: String,
    val body: String,
    val smsDate: Long,
    val archivedAt: Long,
    val delivery: String,
    val sim: Int?,
    val pending: Boolean = true,
)

@Entity(tableName = "sms_spam_sender")
internal data class SpamSender(@PrimaryKey val sender: String)

@Entity(tableName = "incoming_sms")
internal data class IncomingReceipt(
    @PrimaryKey val key: String,
    val smsId: Long,
)

@Entity(tableName = "outgoing_sms")
internal data class OutgoingRequest(
    @PrimaryKey val key: String,
    val smsId: Long? = null,
)

@Entity(tableName = "outgoing_parts", primaryKeys = ["smsId", "part"])
internal data class OutgoingPart(
    val smsId: Long,
    val part: Int,
    val sent: Boolean? = null,
    val delivered: Boolean? = null,
    val syncPending: Boolean = false,
)

internal data class OutgoingSync(
    val smsId: Long,
    val failed: Boolean,
    val submitted: Boolean,
    val deliveryFailed: Boolean,
    val delivered: Boolean,
)

@Dao
internal abstract class SmsMetadataDao {
    @Insert
    abstract suspend fun stageRetainedSpam(rows: List<RetainedSpam>): List<Long>

    @Query("SELECT * FROM retained_spam WHERE pending ORDER BY id LIMIT :limit")
    abstract suspend fun pendingRetainedSpam(limit: Int): List<RetainedSpam>

    @Query("SELECT * FROM retained_spam WHERE NOT pending AND id IN (:ids) AND (:sim IS NULL OR sim = :sim)")
    abstract suspend fun retainedSpam(ids: List<Long>, sim: Int?): List<RetainedSpam>

    @Query("""SELECT * FROM retained_spam WHERE NOT pending AND threadId = :thread
        AND (:sim IS NULL OR sim = :sim) AND (smsDate < :date OR (smsDate = :date AND
        (id > :id OR (:inclusive AND id = :id)))) ORDER BY smsDate DESC, id ASC LIMIT :limit""")
    abstract suspend fun olderRetainedSpam(thread: Long, date: Long, id: Long, inclusive: Boolean, limit: Int, sim: Int?): List<RetainedSpam>

    @Query("""SELECT * FROM retained_spam WHERE NOT pending AND threadId = :thread
        AND (:sim IS NULL OR sim = :sim) AND (smsDate > :date OR (smsDate = :date AND
        (id < :id OR (:inclusive AND id = :id)))) ORDER BY smsDate ASC, id DESC LIMIT :limit""")
    abstract suspend fun newerRetainedSpam(thread: Long, date: Long, id: Long, inclusive: Boolean, limit: Int, sim: Int?): List<RetainedSpam>

    @Query("""SELECT * FROM retained_spam WHERE NOT pending AND threadId = :thread
        AND (:sim IS NULL OR sim = :sim) AND (archivedAt < :time OR (archivedAt = :time AND id > :id))
        ORDER BY archivedAt DESC, id ASC LIMIT :limit""")
    abstract suspend fun retainedSpamHeads(thread: Long, time: Long, id: Long, limit: Int, sim: Int?): List<RetainedSpam>

    @Query("UPDATE retained_spam SET pending = 0 WHERE id = :id")
    protected abstract suspend fun finishRetainedSpam(id: Long)

    @Query("DELETE FROM retained_spam WHERE pending AND id IN (:ids)")
    abstract suspend fun discardRetainedSpam(ids: List<Long>)

    @Query("DELETE FROM archive WHERE smsId = :id AND (smsDate = :date OR smsDate IS NULL)")
    protected abstract suspend fun removeRetainedSource(id: Long, date: Long)

    @Query("SELECT origin FROM archive WHERE smsId = :id AND smsDate = :date AND origin IN ('manual', 'learned', 'sender_rule')")
    protected abstract suspend fun retainedExportOrigin(id: Long, date: Long): String?

    @Transaction
    open suspend fun activateRetainedSpam(row: RetainedSpam) {
        val origin = retainedExportOrigin(row.sourceId, row.smsDate) ?: ArchivedMessage.RETAINED
        finishRetainedSpam(row.id)
        removeRetainedSource(row.sourceId, row.smsDate)
        insertArchive(ArchivedMessage(-row.id, row.archivedAt, row.smsDate, origin))
    }

    @Query(
        """SELECT a.* FROM archive a
            WHERE a.smsId < :before AND
            (a.origin IN ('manual', 'learned', 'sender_rule')
            OR EXISTS (SELECT 1 FROM palay_feedback f
                WHERE f.smsId = a.smsId AND f.smsDate = a.smsDate AND f.active AND f.spam)
            OR (a.origin = 'retained' AND EXISTS (
                SELECT 1 FROM retained_spam r WHERE r.id = -a.smsId AND NOT r.pending
                AND (EXISTS (SELECT 1 FROM palay_feedback f
                    WHERE f.smsId = r.sourceId AND f.smsDate = r.smsDate AND f.active AND f.spam)
                OR EXISTS (SELECT 1 FROM palay_decision d
                    WHERE d.smsId = r.sourceId AND d.smsDate = r.smsDate AND d.finalSpam AND d.origin IN ('adaptive', 'rule'))
                OR EXISTS (SELECT 1 FROM palin_sender_sample s
                    WHERE s.smsId = r.sourceId AND s.smsDate = r.smsDate))
            )))
            ORDER BY a.smsId DESC LIMIT :limit""",
    )
    abstract suspend fun labeledSpamPage(before: Long, limit: Int): List<ArchivedMessage>

    @Query("SELECT sender FROM sms_spam_sender ORDER BY sender")
    abstract fun observeSpamSenders(): Flow<List<String>>

    @Query("SELECT EXISTS(SELECT 1 FROM sms_spam_sender WHERE sender = :sender)")
    abstract suspend fun hasSpamSender(sender: String): Boolean

    @Query("SELECT sender FROM sms_spam_sender WHERE sender IN (:senders)")
    abstract suspend fun spamSenderMatches(senders: List<String>): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun addSpamSender(sender: SpamSender)

    @Query("DELETE FROM sms_spam_sender WHERE sender = :sender")
    abstract suspend fun removeSpamSender(sender: String)

    @Query("DELETE FROM archive WHERE origin = 'sender_rule' AND smsId IN (:ids)")
    abstract suspend fun unarchiveSenderRows(ids: List<Long>)

    @Query("SELECT smsId FROM archive WHERE smsId IN (:ids)")
    abstract suspend fun archivedIds(ids: List<Long>): List<Long>

    @Query("SELECT COUNT(*) FROM archive")
    abstract fun observeArchiveCount(): Flow<Int>

    @Query("SELECT smsId FROM archive WHERE smsId > :after AND archivedAt < :before ORDER BY smsId LIMIT :limit")
    abstract suspend fun archiveIdsForReview(after: Long, before: Long, limit: Int): List<Long>

    @Query(
        """SELECT a.smsId FROM archive a WHERE a.smsId > :after AND a.origin IN ('built_in', 'learned')
            AND NOT EXISTS(SELECT 1 FROM sms_feedback f WHERE f.smsId = a.smsId AND f.spam = 1)
            ORDER BY a.smsId LIMIT :limit""",
    )
    abstract suspend fun automaticArchiveIdsForContactReview(after: Long, limit: Int): List<Long>

    @Query(
        """SELECT a.smsId FROM archive a WHERE a.smsId IN (:ids) AND a.archivedAt < :before AND a.origin <> 'sender_rule'
            AND NOT EXISTS(SELECT 1 FROM sms_feedback f WHERE f.smsId = a.smsId AND f.spam = 1)""",
    )
    abstract suspend fun archiveIdsForRestore(ids: List<Long>, before: Long): List<Long>

    @Query(
        """SELECT smsId FROM archive WHERE smsId IN (:ids)
            UNION SELECT smsId FROM sms_archive_override WHERE smsId IN (:ids)""",
    )
    abstract suspend fun notificationExcludedIds(ids: List<Long>): List<Long>

    @Query("SELECT smsId, archivedAt, smsDate, origin FROM archive WHERE smsDate IS NULL ORDER BY smsId LIMIT :limit")
    abstract suspend fun undatedArchive(limit: Int): List<ArchivedMessage>

    @androidx.room.Update(entity = ArchivedMessage::class)
    abstract suspend fun updateArchiveDates(rows: List<ArchivedPosition>)

    @Query(
        """SELECT smsId, archivedAt FROM archive
            WHERE archivedAt <= :date AND (archivedAt < :date OR smsId < :id OR (:inclusive AND smsId = :id))
            ORDER BY archivedAt DESC, smsId DESC LIMIT :limit""",
    )
    abstract suspend fun olderArchive(date: Long, id: Long, inclusive: Boolean, limit: Int): List<ArchiveListPosition>

    @Query(
        """SELECT smsId, archivedAt FROM archive
            WHERE archivedAt >= :date AND (archivedAt > :date OR smsId > :id OR (:inclusive AND smsId = :id))
            ORDER BY archivedAt, smsId LIMIT :limit""",
    )
    abstract suspend fun newerArchive(date: Long, id: Long, inclusive: Boolean, limit: Int): List<ArchiveListPosition>

    @Query("SELECT smsId, archivedAt FROM archive WHERE smsId IN (:ids)")
    abstract suspend fun archiveListPositions(ids: List<Long>): List<ArchiveListPosition>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertArchive(row: ArchivedMessage): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun insertArchives(rows: List<ArchivedMessage>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun enqueueArchiveReads(rows: List<PendingArchiveRead>)

    @Transaction
    open suspend fun archive(row: ArchivedMessage) {
        if (insertArchive(row) != -1L && row.smsDate != null) {
            enqueueArchiveReads(listOf(PendingArchiveRead(row.smsId, row.smsDate)))
        }
    }

    @Transaction
    open suspend fun archiveAll(rows: List<ArchivedMessage>) {
        val inserted = insertArchives(rows)
        val pending = rows.mapIndexedNotNull { index, row ->
            row.smsDate?.takeIf { inserted[index] != -1L }?.let { PendingArchiveRead(row.smsId, it) }
        }
        if (pending.isNotEmpty()) enqueueArchiveReads(pending)
    }

    @Query("SELECT EXISTS(SELECT 1 FROM archive_read_pending)")
    abstract fun observePendingArchiveReads(): Flow<Boolean>

    @Query("SELECT * FROM archive_read_pending WHERE smsId < :before ORDER BY smsId DESC LIMIT :limit")
    abstract suspend fun pendingArchiveReads(before: Long, limit: Int): List<PendingArchiveRead>

    @Query("DELETE FROM archive_read_pending WHERE smsId IN (:ids)")
    abstract suspend fun completeArchiveReads(ids: List<Long>)

    @Query("DELETE FROM archive WHERE smsId IN (:ids)")
    abstract suspend fun unarchive(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun rememberRestored(rows: List<SmsArchiveOverride>)

    @Transaction
    open suspend fun restore(ids: List<Long>) {
        rememberRestored(ids.map(::SmsArchiveOverride))
        unarchive(ids)
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun saveClassification(row: SmsClassification)

    @Query(
        """SELECT EXISTS(SELECT 1 FROM archive WHERE smsId = :id)
            OR EXISTS(SELECT 1 FROM sms_classification WHERE smsId = :id)
            OR EXISTS(SELECT 1 FROM sms_feedback WHERE smsId = :id)
            OR EXISTS(SELECT 1 FROM sms_archive_override WHERE smsId = :id)
            OR EXISTS(SELECT 1 FROM adaptive_candidates WHERE smsId = :id)
            OR EXISTS(SELECT 1 FROM palay_decision WHERE smsId = :id)
            OR EXISTS(SELECT 1 FROM palay_candidate WHERE smsId = :id)""",
    )
    abstract suspend fun hasRouting(id: Long): Boolean

    @Query("DELETE FROM sms_classification WHERE smsId IN (:ids)")
    protected abstract suspend fun clearClassification(ids: List<Long>)

    @Query("DELETE FROM sms_feedback WHERE smsId IN (:ids)")
    protected abstract suspend fun clearCorrection(ids: List<Long>)

    @Query("DELETE FROM sms_archive_override WHERE smsId IN (:ids)")
    protected abstract suspend fun clearRestoreOverride(ids: List<Long>)

    @Query("DELETE FROM adaptive_candidates WHERE smsId IN (:ids)")
    protected abstract suspend fun clearAdaptiveCandidate(ids: List<Long>)

    @Query("DELETE FROM palay_candidate WHERE smsId IN (:ids)")
    protected abstract suspend fun clearPalinCandidate(ids: List<Long>)

    @Query("DELETE FROM palay_decision WHERE smsId IN (:ids)")
    protected abstract suspend fun clearPalinDecision(ids: List<Long>)

    @Transaction
    open suspend fun clearReusedMessageRouting(id: Long) {
        if (!hasRouting(id)) return
        clearRouting(listOf(id))
    }

    @Transaction
    open suspend fun clearReusedMessageRouting(ids: List<Long>) = clearRouting(ids)

    private suspend fun clearRouting(ids: List<Long>) {
        unarchive(ids)
        clearClassification(ids)
        clearCorrection(ids)
        clearRestoreOverride(ids)
        clearAdaptiveCandidate(ids)
        clearPalinCandidate(ids)
        clearPalinDecision(ids)
    }

    @Query(
        """SELECT NOT EXISTS(SELECT 1 FROM sms_archive_override WHERE smsId = :id)
            AND NOT EXISTS(SELECT 1 FROM sms_feedback WHERE smsId = :id AND spam IS NOT NULL)""",
    )
    abstract suspend fun canAutoArchive(id: Long): Boolean

    @Query(
        """SELECT smsId FROM sms_archive_override WHERE smsId IN (:ids)
            UNION SELECT smsId FROM sms_feedback WHERE smsId IN (:ids) AND spam IS NOT NULL""",
    )
    abstract suspend fun autoArchiveExcludedIds(ids: List<Long>): List<Long>

    @Query(
        """SELECT a.smsId, a.smsDate FROM archive a
            WHERE a.smsId IN (:ids) AND a.smsDate IS NOT NULL AND a.origin <> 'legacy'
            UNION SELECT d.smsId, d.smsDate FROM palay_decision d WHERE d.smsId IN (:ids)
                AND NOT EXISTS (SELECT 1 FROM archive a WHERE a.smsId = d.smsId AND a.smsDate IS NOT NULL AND a.origin <> 'legacy')""",
    )
    abstract suspend fun datedRouting(ids: List<Long>): List<ArchivedPosition>

    @Query("SELECT smsId FROM incoming_sms WHERE `key` = :key")
    abstract suspend fun receivedSmsId(key: String): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    protected abstract suspend fun rememberIncoming(row: IncomingReceipt)

    @Transaction
    open suspend fun completeIncoming(
        receipt: IncomingReceipt,
        prediction: SmsClassification?,
        archivedAt: Long?,
        origin: String,
    ): Boolean {
        if (prediction != null) saveClassification(prediction)
        if (archivedAt != null && canAutoArchive(receipt.smsId)) {
            archive(ArchivedMessage(receipt.smsId, archivedAt, archivedAt, origin))
        }
        rememberIncoming(receipt)
        return notificationExcludedIds(listOf(receipt.smsId)).isNotEmpty()
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun reserveSend(request: OutgoingRequest): Long

    @Query("DELETE FROM outgoing_sms WHERE `key` = :key AND smsId IS NULL")
    abstract suspend fun releaseUnattachedSend(key: String)

    @Query("SELECT smsId FROM outgoing_sms WHERE `key` = :key")
    abstract suspend fun outgoingSmsId(key: String): Long?

    @Query("SELECT `key` FROM outgoing_sms WHERE smsId = :id LIMIT 1")
    abstract suspend fun outgoingRequestKey(id: Long): String?

    @Query("UPDATE outgoing_sms SET smsId = :smsId WHERE `key` = :key")
    protected abstract suspend fun attachSend(key: String, smsId: Long)

    @Query("UPDATE outgoing_sms SET smsId = NULL WHERE smsId = :smsId")
    protected abstract suspend fun detachPreviousSend(smsId: Long)

    @Query("DELETE FROM outgoing_parts WHERE smsId = :smsId")
    protected abstract suspend fun clearOutgoingParts(smsId: Long)

    @Insert
    protected abstract suspend fun addParts(parts: List<OutgoingPart>)

    @Transaction
    open suspend fun startSend(key: String, smsId: Long, count: Int) {
        detachPreviousSend(smsId)
        clearOutgoingParts(smsId)
        attachSend(key, smsId)
        addParts(List(count) { index -> OutgoingPart(smsId, index) })
    }

    @Query("UPDATE outgoing_parts SET sent = :success, syncPending = 1 WHERE smsId = :id AND part = :part AND sent IS NULL")
    abstract suspend fun recordSent(id: Long, part: Int, success: Boolean): Int

    @Query("UPDATE outgoing_parts SET delivered = :success, syncPending = 1 WHERE smsId = :id AND part = :part AND delivered IS NULL")
    abstract suspend fun recordDelivery(id: Long, part: Int, success: Boolean): Int

    @Query("UPDATE outgoing_parts SET sent = 0, syncPending = 1 WHERE smsId = :id AND sent IS NULL")
    abstract suspend fun failUnsubmittedParts(id: Long)

    @Query(
        """SELECT smsId,
            MAX(CASE WHEN sent = 0 THEN 1 ELSE 0 END) AS failed,
            MIN(CASE WHEN sent = 1 OR delivered IS NOT NULL THEN 1 ELSE 0 END) AS submitted,
            MAX(CASE WHEN delivered = 0 THEN 1 ELSE 0 END) AS deliveryFailed,
            MIN(CASE WHEN delivered = 1 THEN 1 ELSE 0 END) AS delivered
            FROM outgoing_parts WHERE smsId IN (
                SELECT DISTINCT smsId FROM outgoing_parts
                WHERE smsId > :after AND smsId <= :through AND syncPending = 1
                ORDER BY smsId LIMIT :limit
            )
            GROUP BY smsId ORDER BY smsId""",
    )
    abstract suspend fun pendingOutgoingUpdates(after: Long, through: Long, limit: Int): List<OutgoingSync>

    @Query("UPDATE outgoing_parts SET syncPending = 0 WHERE smsId IN (:ids) AND syncPending = 1")
    abstract suspend fun finishOutgoingUpdates(ids: List<Long>)


}

@Database(
    entities = [
        ArchivedMessage::class,
        PendingArchiveRead::class,
        RetainedSpam::class,
        SpamSender::class,
        SmsClassification::class,
        IncomingReceipt::class,
        OutgoingRequest::class,
        OutgoingPart::class,
        SmsFeedback::class,
        SmsArchiveOverride::class,
        SmsScan::class,
        AdaptivePreferences::class,
        AdaptiveRule::class,
        AdaptiveFeedback::class,
        AdaptiveCandidate::class,
        PalinLearningState::class,
        PalinFeedback::class,
        PalinDecisionRecord::class,
        PalinCandidate::class,
        PalinSenderScan::class,
        PalinSenderSample::class,
        UnsubscribeCandidate::class,
        UnsubscribeScanState::class,
        UnsubscribeScanRow::class,
        UnsubscribeScanInstruction::class,
        UnsubscribeAttempt::class,
        UnsubscribeBatch::class,
        UnsubscribeSenderEvidence::class,
        UnsubscribeProviderSend::class,
    ],
    views = [SmsReview::class, UnsubscribeEligibleCandidate::class],
    version = 25,
    exportSchema = false,
)
internal abstract class SmsMetadataDatabase : RoomDatabase() {
    abstract fun metadata(): SmsMetadataDao
    abstract fun classifications(): ClassificationDao
    abstract fun adaptiveSpam(): AdaptiveSpamDao
    abstract fun palinLearning(): PalinLearningDao
    abstract fun bulkUnsubscribe(): BulkUnsubscribeDao

    companion object {
        fun open(context: Context): SmsMetadataDatabase =
            Room.databaseBuilder(context, SmsMetadataDatabase::class.java, "sms-metadata.db")
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8)
                .addMigrations(MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14)
                .addMigrations(MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17, MIGRATION_17_18)
                .addMigrations(MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21)
                .addMigrations(MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25)
                .build()

        private val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE retained_spam (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, sourceId INTEGER NOT NULL,
                    threadId INTEGER NOT NULL, address TEXT NOT NULL, body TEXT NOT NULL, smsDate INTEGER NOT NULL,
                    archivedAt INTEGER NOT NULL, delivery TEXT NOT NULL, sim INTEGER, pending INTEGER NOT NULL)""")
                db.execSQL("CREATE INDEX index_retained_spam_threadId_smsDate_id ON retained_spam (threadId, smsDate, id)")
                db.execSQL("CREATE INDEX index_retained_spam_pending_id ON retained_spam (pending, id)")
            }
        }

        private val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE archive_read_pending (smsId INTEGER NOT NULL PRIMARY KEY, smsDate INTEGER NOT NULL,
                    FOREIGN KEY(smsId) REFERENCES archive(smsId) ON UPDATE NO ACTION ON DELETE CASCADE)""")
                db.execSQL("INSERT INTO archive_read_pending (smsId, smsDate) SELECT smsId, smsDate FROM archive WHERE smsDate IS NOT NULL")
            }
        }

        private val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE palin_sender_scan (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    sender TEXT NOT NULL, enabled INTEGER NOT NULL, afterId INTEGER NOT NULL, throughId INTEGER)""")
                db.execSQL("CREATE UNIQUE INDEX index_palin_sender_scan_sender ON palin_sender_scan (sender)")
                db.execSQL("""CREATE TABLE palin_sender_sample (smsId INTEGER NOT NULL PRIMARY KEY,
                    smsDate INTEGER NOT NULL, sender TEXT NOT NULL, sample TEXT, vector BLOB)""")
                db.execSQL("CREATE INDEX index_palin_sender_sample_sender ON palin_sender_sample (sender)")
                db.execSQL("CREATE INDEX index_palin_sender_sample_sample_smsId ON palin_sender_sample (sample, smsId)")
                db.execSQL("INSERT INTO palin_sender_scan (sender, enabled, afterId) SELECT sender, 1, 0 FROM sms_spam_sender")
            }
        }

        private val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE palay_learning (
                    id INTEGER NOT NULL PRIMARY KEY, revision INTEGER NOT NULL, trainedRevision INTEGER NOT NULL,
                    baseVersion TEXT NOT NULL, baseHash TEXT NOT NULL, featureVersion INTEGER NOT NULL,
                    adaptiveVersion INTEGER NOT NULL, weights BLOB, effective INTEGER NOT NULL, trainedAt INTEGER,
                    indexedThrough INTEGER NOT NULL)""")
                db.execSQL("""CREATE TABLE palay_feedback (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, smsId INTEGER NOT NULL, smsDate INTEGER NOT NULL,
                    fingerprint TEXT NOT NULL, spam INTEGER NOT NULL, reviewedAt INTEGER NOT NULL, active INTEGER NOT NULL,
                    previousId INTEGER, before TEXT, family INTEGER NOT NULL, sample TEXT, vector BLOB, featureSpace TEXT)""")
                db.execSQL("CREATE INDEX index_palay_feedback_smsId_smsDate_fingerprint_active ON palay_feedback (smsId, smsDate, fingerprint, active)")
                db.execSQL("""CREATE TABLE palay_decision (
                    smsId INTEGER NOT NULL PRIMARY KEY, smsDate INTEGER NOT NULL, fingerprint TEXT NOT NULL, category TEXT NOT NULL,
                    baseSpam INTEGER NOT NULL, finalSpam INTEGER NOT NULL, baseProbability REAL NOT NULL, adaptiveDelta REAL NOT NULL,
                    reason TEXT NOT NULL, guard TEXT NOT NULL, origin TEXT NOT NULL, influenced INTEGER NOT NULL,
                    baseVersion TEXT NOT NULL, baseHash TEXT NOT NULL, routingVersion INTEGER NOT NULL)""")
                db.execSQL("""CREATE TABLE palay_candidate (
                    matchKey TEXT NOT NULL, smsId INTEGER NOT NULL, pending INTEGER NOT NULL, PRIMARY KEY (matchKey, smsId))""")
                db.execSQL("CREATE INDEX index_palay_candidate_smsId ON palay_candidate (smsId)")
                db.execSQL("CREATE INDEX index_palay_candidate_pending_smsId ON palay_candidate (pending, smsId)")
                db.execSQL("""WITH protected_rules AS (
                    SELECT r.fingerprint, r.contextKey, r.intentKey FROM adaptive_rules r
                    WHERE r.enabled AND EXISTS (
                        SELECT 1 FROM adaptive_feedback f WHERE f.fingerprint = r.fingerprint AND NOT f.spam
                        AND f.id = (SELECT MAX(v.id) FROM adaptive_feedback v
                            WHERE v.fingerprint = f.fingerprint AND v.smsId = f.smsId)
                    )
                ) UPDATE adaptive_candidates SET pending = 1 WHERE
                    fingerprint IN (SELECT fingerprint FROM protected_rules)
                    OR exactKey IN (SELECT fingerprint FROM protected_rules)
                    OR contextKey IN (SELECT contextKey FROM protected_rules WHERE contextKey IS NOT NULL)
                    OR intentKey IN (SELECT intentKey FROM protected_rules WHERE intentKey IS NOT NULL)""")
            }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sms_classification ADD COLUMN version INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE sms_classification ADD COLUMN confidence TEXT NOT NULL DEFAULT 'LIMITED'")
                db.execSQL("ALTER TABLE sms_classification ADD COLUMN reasons TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE sms_classification ADD COLUMN protection INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS sms_feedback (
                        smsId INTEGER NOT NULL PRIMARY KEY, category TEXT, spam INTEGER, reviewedAt INTEGER NOT NULL,
                        predictionAtReview TEXT NOT NULL, versionAtReview INTEGER NOT NULL
                    )""",
                )
                db.execSQL("CREATE TABLE IF NOT EXISTS sms_archive_override (smsId INTEGER NOT NULL PRIMARY KEY)")
                db.execSQL(
                    """CREATE TABLE IF NOT EXISTS sms_scan (
                        id INTEGER NOT NULL PRIMARY KEY, version INTEGER NOT NULL, status TEXT NOT NULL,
                        upperId INTEGER NOT NULL, lastId INTEGER NOT NULL, processed INTEGER NOT NULL,
                        elapsedMillis INTEGER NOT NULL
                    )""",
                )
                db.execSQL("CREATE VIEW `sms_review` AS $CLASSIFICATION_REVIEW_QUERY")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE archive ADD COLUMN smsDate INTEGER")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_archive_smsDate_smsId ON archive(smsDate, smsId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_sms_classification_version_smsId ON sms_classification(version, smsId)")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE archive ADD COLUMN origin TEXT NOT NULL DEFAULT 'legacy'")
                db.execSQL("CREATE INDEX index_archive_origin ON archive(origin)")
                db.execSQL(
                    """CREATE TABLE adaptive_preferences (id INTEGER NOT NULL PRIMARY KEY, salt TEXT NOT NULL,
                        version INTEGER NOT NULL, learning INTEGER NOT NULL, history INTEGER NOT NULL, indexedThrough INTEGER NOT NULL)""",
                )
                db.execSQL(
                    """CREATE TABLE adaptive_rules (fingerprint TEXT NOT NULL PRIMARY KEY, version INTEGER NOT NULL,
                        reason TEXT NOT NULL, enabled INTEGER NOT NULL)""",
                )
                db.execSQL(
                    """CREATE TABLE adaptive_feedback (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, fingerprint TEXT NOT NULL,
                        smsId INTEGER NOT NULL, sample TEXT NOT NULL, spam INTEGER NOT NULL)""",
                )
                db.execSQL("CREATE INDEX index_adaptive_feedback_fingerprint_smsId_id ON adaptive_feedback(fingerprint, smsId, id)")
                db.execSQL(
                    """CREATE TABLE adaptive_candidates (smsId INTEGER NOT NULL PRIMARY KEY, fingerprint TEXT NOT NULL,
                        pending INTEGER NOT NULL)""",
                )
                db.execSQL("CREATE INDEX index_adaptive_candidates_fingerprint ON adaptive_candidates(fingerprint)")
                db.execSQL("CREATE INDEX index_adaptive_candidates_pending_smsId ON adaptive_candidates(pending, smsId)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE adaptive_rules ADD COLUMN contextKey TEXT")
                db.execSQL("ALTER TABLE adaptive_rules ADD COLUMN contextIndexed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX index_adaptive_rules_contextKey ON adaptive_rules(contextKey)")
                db.execSQL("ALTER TABLE adaptive_candidates ADD COLUMN contextKey TEXT")
                db.execSQL("CREATE INDEX index_adaptive_candidates_contextKey ON adaptive_candidates(contextKey)")
                db.execSQL("UPDATE adaptive_preferences SET indexedThrough = 0")
                db.execSQL(
                    """UPDATE adaptive_candidates SET pending = 1
                        WHERE fingerprint IN (SELECT fingerprint FROM adaptive_rules)""",
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE adaptive_rules ADD COLUMN intentKey TEXT")
                db.execSQL("ALTER TABLE adaptive_rules ADD COLUMN intentIndexed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("CREATE INDEX index_adaptive_rules_intentKey ON adaptive_rules(intentKey)")
                db.execSQL("ALTER TABLE adaptive_candidates ADD COLUMN intentKey TEXT")
                db.execSQL("CREATE INDEX index_adaptive_candidates_intentKey ON adaptive_candidates(intentKey)")
                db.execSQL("UPDATE adaptive_preferences SET indexedThrough = 0")
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE unsubscribe_candidates (sim INTEGER NOT NULL, recipient TEXT NOT NULL,
                        address TEXT NOT NULL, messageCount INTEGER NOT NULL, PRIMARY KEY(sim, recipient))""",
                )
                db.execSQL(
                    """CREATE TABLE unsubscribe_attempts (`key` TEXT NOT NULL PRIMARY KEY, batch TEXT NOT NULL,
                        sim INTEGER NOT NULL, recipient TEXT NOT NULL, address TEXT NOT NULL, messageCount INTEGER NOT NULL,
                        state TEXT NOT NULL, startedAt INTEGER, incomingThrough INTEGER, sentResult INTEGER,
                        delivered INTEGER, confirmedAt INTEGER)""",
                )
                db.execSQL("CREATE UNIQUE INDEX index_unsubscribe_attempts_sim_recipient ON unsubscribe_attempts(sim, recipient)")
                db.execSQL("CREATE INDEX index_unsubscribe_attempts_batch_state_key ON unsubscribe_attempts(batch, state, `key`)")
                db.execSQL(
                    """CREATE TABLE unsubscribe_batch (id INTEGER NOT NULL PRIMARY KEY, token TEXT NOT NULL,
                        sim INTEGER NOT NULL, total INTEGER NOT NULL, status TEXT NOT NULL, stopReason TEXT)""",
                )
            }
        }

        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE unsubscribe_candidates")
                db.execSQL(
                    """CREATE TABLE unsubscribe_candidates (sim INTEGER NOT NULL, recipient TEXT NOT NULL,
                        address TEXT NOT NULL, messageCount INTEGER NOT NULL, destinationKey TEXT, sourceKey TEXT NOT NULL,
                        sourceAddress TEXT NOT NULL, sourceId INTEGER NOT NULL, sourceDate INTEGER NOT NULL,
                        spanStart INTEGER NOT NULL, spanEnd INTEGER NOT NULL, kind TEXT NOT NULL, PRIMARY KEY(sim, recipient))""",
                )
                db.execSQL("CREATE INDEX index_unsubscribe_candidates_sim_destinationKey ON unsubscribe_candidates(sim, destinationKey)")
                db.execSQL(
                    """CREATE TABLE unsubscribe_history (recipient TEXT NOT NULL, sim INTEGER NOT NULL, kind TEXT NOT NULL,
                        PRIMARY KEY(recipient, sim, kind))""",
                )
                db.execSQL("ALTER TABLE unsubscribe_attempts ADD COLUMN sourceKey TEXT")
                db.execSQL("ALTER TABLE unsubscribe_attempts ADD COLUMN sourceId INTEGER")
                db.execSQL("ALTER TABLE unsubscribe_attempts ADD COLUMN sourceDate INTEGER")
                db.execSQL("ALTER TABLE unsubscribe_attempts ADD COLUMN reviewedThrough INTEGER")
                db.execSQL("ALTER TABLE unsubscribe_attempts ADD COLUMN kind TEXT NOT NULL DEFAULT 'bulk'")
                db.execSQL("UPDATE unsubscribe_attempts SET state = 'skipped' WHERE state = 'pending'")
            }
        }

        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM unsubscribe_candidates")
                db.execSQL("ALTER TABLE unsubscribe_candidates ADD COLUMN mixedUse INTEGER NOT NULL DEFAULT 0")
                db.execSQL("DROP TABLE unsubscribe_history")
                db.execSQL("CREATE TABLE unsubscribe_service_senders (recipient TEXT NOT NULL PRIMARY KEY)")
                db.execSQL(
                    """CREATE TABLE unsubscribe_attempts_new (`key` TEXT NOT NULL PRIMARY KEY, batch TEXT NOT NULL,
                        sim INTEGER NOT NULL, recipient TEXT NOT NULL, address TEXT NOT NULL, messageCount INTEGER NOT NULL,
                        sourceSim INTEGER NOT NULL, state TEXT NOT NULL, startedAt INTEGER, incomingThrough INTEGER,
                        sentResult INTEGER, delivered INTEGER, confirmedAt INTEGER, sourceKey TEXT, sourceId INTEGER,
                        sourceDate INTEGER, kind TEXT NOT NULL DEFAULT 'bulk')""",
                )
                db.execSQL(
                    """INSERT INTO unsubscribe_attempts_new (`key`, batch, sim, recipient, address, messageCount, sourceSim,
                        state, startedAt, incomingThrough, sentResult, delivered, confirmedAt, sourceKey, sourceId, sourceDate, kind)
                        SELECT `key`, batch, sim, recipient, address, messageCount, sim, state, startedAt, incomingThrough,
                        sentResult, delivered, confirmedAt, sourceKey, sourceId, sourceDate, kind FROM unsubscribe_attempts""",
                )
                db.execSQL("DROP TABLE unsubscribe_attempts")
                db.execSQL("ALTER TABLE unsubscribe_attempts_new RENAME TO unsubscribe_attempts")
                db.execSQL("CREATE INDEX index_unsubscribe_attempts_sim_recipient ON unsubscribe_attempts(sim, recipient)")
                db.execSQL("CREATE UNIQUE INDEX index_unsubscribe_attempts_batch_recipient ON unsubscribe_attempts(batch, recipient)")
                db.execSQL("CREATE INDEX index_unsubscribe_attempts_batch_state_key ON unsubscribe_attempts(batch, state, `key`)")
            }
        }

        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE unsubscribe_attempts ADD COLUMN simSlot INTEGER")
                db.execSQL("ALTER TABLE unsubscribe_attempts ADD COLUMN simCardId INTEGER")
                db.execSQL("DROP INDEX index_unsubscribe_attempts_batch_recipient")
                db.execSQL("CREATE UNIQUE INDEX index_unsubscribe_attempts_batch_sim_recipient ON unsubscribe_attempts(batch, sim, recipient)")
                db.execSQL("CREATE INDEX index_unsubscribe_attempts_sourceSim_recipient ON unsubscribe_attempts(sourceSim, recipient)")
                db.execSQL(
                    """CREATE TABLE unsubscribe_batch_new (id INTEGER NOT NULL PRIMARY KEY, token TEXT NOT NULL,
                        total INTEGER NOT NULL, status TEXT NOT NULL, stopReason TEXT)""",
                )
                db.execSQL(
                    """INSERT INTO unsubscribe_batch_new (id, token, total, status, stopReason)
                        SELECT id, token, total, status, stopReason FROM unsubscribe_batch""",
                )
                db.execSQL("DROP TABLE unsubscribe_batch")
                db.execSQL("ALTER TABLE unsubscribe_batch_new RENAME TO unsubscribe_batch")
            }
        }

        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE unsubscribe_matches (sim INTEGER NOT NULL, recipient TEXT NOT NULL,
                        sourceDate INTEGER NOT NULL, sourceId INTEGER NOT NULL,
                        PRIMARY KEY (sim, recipient, sourceDate, sourceId))""",
                )
            }
        }

        private val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE unsubscribe_service_senders")
                db.execSQL("DROP TABLE unsubscribe_candidates")
                db.execSQL("DELETE FROM unsubscribe_matches")
                db.execSQL(
                    """CREATE TABLE unsubscribe_candidates (sim INTEGER NOT NULL, recipient TEXT NOT NULL, address TEXT NOT NULL,
                        messageCount INTEGER NOT NULL, destinationKey TEXT, sourceKey TEXT NOT NULL, sourceAddress TEXT NOT NULL,
                        sourceId INTEGER NOT NULL, sourceDate INTEGER NOT NULL, spanStart INTEGER NOT NULL, spanEnd INTEGER NOT NULL,
                        kind TEXT NOT NULL, recommended INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (sim, recipient))""",
                )
                db.execSQL("CREATE INDEX index_unsubscribe_candidates_sim_destinationKey ON unsubscribe_candidates(sim, destinationKey)")
                db.execSQL(
                    """CREATE TABLE unsubscribe_sender_evidence (sim INTEGER NOT NULL, recipient TEXT NOT NULL,
                        promotional INTEGER NOT NULL, other INTEGER NOT NULL, PRIMARY KEY (sim, recipient))""",
                )
                db.execSQL(
                    """UPDATE unsubscribe_batch SET status = 'stopped', stopReason = 'verification'
                        WHERE status IN ('running', 'paused') AND EXISTS (
                            SELECT 1 FROM unsubscribe_attempts WHERE batch = token AND state = 'pending'
                        ) AND NOT EXISTS (
                            SELECT 1 FROM unsubscribe_attempts WHERE batch = token AND state = 'sending'
                        )""",
                )
            }
        }

        private val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE unsubscribe_sender_evidence ADD COLUMN latestPromotion INTEGER")
                db.execSQL("ALTER TABLE unsubscribe_attempts ADD COLUMN sentAt INTEGER")
                db.execSQL(
                    """CREATE TABLE unsubscribe_provider_sends (sim INTEGER NOT NULL, recipient TEXT NOT NULL,
                        date INTEGER NOT NULL, PRIMARY KEY (sim, recipient))""",
                )
                db.execSQL("CREATE VIEW `unsubscribe_eligible_candidates` AS $UNSUBSCRIBE_ELIGIBLE_QUERY")
            }
        }

        private val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) = Unit
        }

        private val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS sms_spam_sender (sender TEXT NOT NULL PRIMARY KEY)")
            }
        }

        private val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sms_scan ADD COLUMN lastCompletedAt INTEGER")
            }
        }

        private val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sms_scan ADD COLUMN ruleUpdateFrom INTEGER")
            }
        }

        private val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX index_archive_archivedAt_smsId ON archive (archivedAt, smsId)")
            }
        }

        private val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sms_scan ADD COLUMN addedToSpam INTEGER")
            }
        }

        private val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE adaptive_candidates ADD COLUMN exactKey TEXT")
                db.execSQL("CREATE INDEX index_adaptive_candidates_exactKey ON adaptive_candidates (exactKey)")
            }
        }

        private val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE unsubscribe_matches")
                db.execSQL("CREATE INDEX index_unsubscribe_candidates_sim_sourceKey ON unsubscribe_candidates(sim, sourceKey)")
                db.execSQL("CREATE TABLE unsubscribe_scan_state (id INTEGER NOT NULL PRIMARY KEY, version INTEGER NOT NULL, checkedAt INTEGER, salt TEXT NOT NULL)")
                db.execSQL(
                    """CREATE TABLE unsubscribe_scan_rows (id INTEGER NOT NULL PRIMARY KEY, fingerprint TEXT NOT NULL,
                        sim INTEGER NOT NULL, recipient TEXT NOT NULL, date INTEGER NOT NULL, outgoing INTEGER NOT NULL,
                        promotional INTEGER NOT NULL, standalonePromotion INTEGER NOT NULL, other INTEGER NOT NULL,
                        matching INTEGER NOT NULL, rawSenderHash TEXT)""",
                )
                db.execSQL("CREATE INDEX index_unsubscribe_scan_rows_sim_recipient_outgoing_date ON unsubscribe_scan_rows(sim, recipient, outgoing, date)")
                db.execSQL(
                    """CREATE TABLE unsubscribe_scan_instructions (sim INTEGER NOT NULL, recipient TEXT NOT NULL,
                        address TEXT NOT NULL, messageCount INTEGER NOT NULL, destinationKey TEXT, sourceKey TEXT NOT NULL,
                        sourceAddress TEXT NOT NULL, sourceId INTEGER NOT NULL, sourceDate INTEGER NOT NULL,
                        spanStart INTEGER NOT NULL, spanEnd INTEGER NOT NULL, kind TEXT NOT NULL,
                        recommended INTEGER NOT NULL DEFAULT 0, PRIMARY KEY (sim, recipient, sourceDate, sourceId))""",
                )
                db.execSQL("CREATE INDEX index_unsubscribe_scan_instructions_sourceId ON unsubscribe_scan_instructions(sourceId)")
            }
        }
    }
}
