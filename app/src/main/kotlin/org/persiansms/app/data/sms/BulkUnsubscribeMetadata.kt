package org.persiansms.app.data.sms

import androidx.room.Dao
import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(
    tableName = "unsubscribe_candidates",
    primaryKeys = ["sim", "recipient"],
    indices = [Index(value = ["sim", "destinationKey"])],
)
internal data class UnsubscribeCandidate(
    val sim: Int,
    val recipient: String,
    val address: String,
    val messageCount: Long,
    val destinationKey: String?,
    val sourceKey: String,
    val sourceAddress: String,
    val sourceId: Long,
    val sourceDate: Long,
    val spanStart: Int,
    val spanEnd: Int,
    val kind: String,
    @ColumnInfo(defaultValue = "0") val mixedUse: Boolean = false,
)

@Entity(tableName = "unsubscribe_service_senders")
internal data class UnsubscribeServiceSender(@PrimaryKey val recipient: String)

@Entity(
    tableName = "unsubscribe_attempts",
    indices = [
        Index(value = ["sim", "recipient"]),
        Index(value = ["batch", "recipient"], unique = true),
        Index(value = ["batch", "state", "key"]),
    ],
)
internal data class UnsubscribeAttempt(
    @PrimaryKey val key: String,
    val batch: String,
    val sim: Int,
    val recipient: String,
    val address: String,
    val messageCount: Long,
    val sourceSim: Int,
    val state: String = "pending",
    val startedAt: Long? = null,
    val incomingThrough: Long? = null,
    val sentResult: Int? = null,
    val delivered: Boolean? = null,
    val confirmedAt: Long? = null,
    val sourceKey: String? = null,
    val sourceId: Long? = null,
    val sourceDate: Long? = null,
    @ColumnInfo(defaultValue = "'bulk'") val kind: String = "bulk",
)

@Entity(tableName = "unsubscribe_batch")
internal data class UnsubscribeBatch(
    @PrimaryKey val id: Int = 1,
    val token: String,
    val sim: Int,
    val total: Int,
    val status: String = "running",
    val stopReason: String? = null,
)

internal data class UnsubscribeProgress(
    val sim: Int,
    val total: Int,
    val status: String,
    val stopReason: String?,
    val finished: Int,
)

internal data class UnsubscribeRecipient(
    val recipient: String,
    val address: String,
    val messageCount: Long,
    val state: String?,
    val startedAt: Long?,
    val delivered: Boolean?,
    val confirmedAt: Long?,
    val sourceAddress: String?,
    val sourceId: Long?,
    val sourceDate: Long?,
    val spanStart: Int?,
    val spanEnd: Int?,
    val sourceSim: Int?,
    val kind: String,
    val mixedUse: Boolean,
) {
    val selectable: Boolean get() = kind == "bulk"
    val individual: Boolean get() = kind == "individual"
}

internal data class UnsubscribeSelection(val recipient: String, val address: String, val mixedUse: Boolean)

internal data class UnsubscribeRecipientCount(val kind: String, val total: Int)

private const val reviewCandidateSim = """(c.sim = :sim OR (c.sim = -1 AND NOT EXISTS (
    SELECT 1 FROM unsubscribe_candidates known WHERE known.sim = :sim AND known.recipient = c.recipient
)))"""

@Dao
internal abstract class BulkUnsubscribeDao {
    @Query("DELETE FROM unsubscribe_candidates")
    abstract suspend fun clearCandidates()

    @Query("DELETE FROM unsubscribe_service_senders")
    abstract suspend fun clearServiceSenders()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun saveServiceSenders(rows: List<UnsubscribeServiceSender>)

    @Query("SELECT recipient FROM unsubscribe_service_senders WHERE recipient IN (:keys)")
    abstract suspend fun serviceSenders(keys: Set<String>): List<String>

    @Query(
        """UPDATE unsubscribe_candidates SET mixedUse = 1 WHERE EXISTS (
            SELECT 1 FROM unsubscribe_service_senders s WHERE s.recipient IN (sourceKey, destinationKey)
        )""",
    )
    abstract suspend fun markMixedUse()

    @Query("SELECT * FROM unsubscribe_candidates WHERE sim = :sim AND recipient IN (:recipients) ORDER BY recipient")
    abstract suspend fun candidates(sim: Int, recipients: Set<String>): List<UnsubscribeCandidate>

    @Query(
        """SELECT c.* FROM unsubscribe_candidates c WHERE $reviewCandidateSim
            AND c.recipient IN (:recipients) ORDER BY c.recipient""",
    )
    abstract suspend fun approvedCandidates(sim: Int, recipients: Set<String>): List<UnsubscribeCandidate>

    @Query(
        """SELECT c.recipient, c.address, c.mixedUse FROM unsubscribe_candidates c
            WHERE $reviewCandidateSim AND c.kind = 'bulk' ORDER BY c.recipient""",
    )
    abstract suspend fun selectAll(sim: Int): List<UnsubscribeSelection>

    @Query(
        """SELECT CASE priority WHEN 0 THEN 'bulk' WHEN 1 THEN 'individual' WHEN 2 THEN 'ambiguous'
                     WHEN 3 THEN 'no_reply' ELSE 'invalid' END AS kind, COUNT(*) AS total
            FROM (
                SELECT MIN(CASE c.kind WHEN 'bulk' THEN 0 WHEN 'individual' THEN 1 WHEN 'ambiguous' THEN 2
                             WHEN 'no_reply' THEN 3 ELSE 4 END) AS priority
                FROM unsubscribe_candidates c
                WHERE $reviewCandidateSim AND c.kind <> 'alternative'
                GROUP BY COALESCE(c.destinationKey, NULLIF(c.sourceKey, ''), NULLIF(c.sourceAddress, ''), c.recipient)
            ) GROUP BY priority ORDER BY priority""",
    )
    abstract fun recipientCounts(sim: Int): Flow<List<UnsubscribeRecipientCount>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveCandidates(candidates: List<UnsubscribeCandidate>)

    @Query(
        """SELECT c.recipient, c.address, c.messageCount + CASE WHEN c.sim = -1 THEN 0 ELSE COALESCE((
                    SELECT u.messageCount FROM unsubscribe_candidates u WHERE u.sim = -1 AND u.recipient = c.recipient
                   ), 0) END AS messageCount,
                   a.state, a.startedAt, a.delivered, a.confirmedAt, c.sourceAddress, c.sourceId, c.sourceDate,
                   c.spanStart, c.spanEnd, c.sim AS sourceSim, c.kind, c.mixedUse
            FROM unsubscribe_candidates c LEFT JOIN unsubscribe_attempts a ON a.rowid = (
                SELECT h.rowid FROM unsubscribe_attempts h WHERE h.sim = :sim AND h.recipient = c.destinationKey
                ORDER BY h.rowid DESC LIMIT 1
            )
            WHERE $reviewCandidateSim AND c.recipient > :after
            UNION ALL
            SELECT a.recipient, a.address, a.messageCount, a.state, a.startedAt, a.delivered, a.confirmedAt,
                   NULL AS sourceAddress, NULL AS sourceId, NULL AS sourceDate, NULL AS spanStart, NULL AS spanEnd,
                   NULL AS sourceSim, 'history' AS kind, 0 AS mixedUse
            FROM unsubscribe_attempts a WHERE a.sim = :sim AND a.recipient > :after
              AND a.rowid = (SELECT h.rowid FROM unsubscribe_attempts h WHERE h.sim = a.sim AND h.recipient = a.recipient
                  ORDER BY h.rowid DESC LIMIT 1)
              AND NOT EXISTS (SELECT 1 FROM unsubscribe_candidates c WHERE c.sim IN (a.sim, -1) AND c.destinationKey = a.recipient)
            ORDER BY recipient LIMIT :limit""",
    )
    abstract fun review(sim: Int, after: String, limit: Int): Flow<List<UnsubscribeRecipient>>

    @Query("SELECT sim FROM unsubscribe_candidates UNION SELECT sim FROM unsubscribe_attempts ORDER BY sim")
    abstract fun reviewSims(): Flow<List<Int>>

    @Insert
    abstract suspend fun addAttempts(attempts: List<UnsubscribeAttempt>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveBatch(batch: UnsubscribeBatch)

    @Query("SELECT * FROM unsubscribe_batch WHERE id = 1")
    abstract suspend fun batch(): UnsubscribeBatch?

    @Query("""SELECT EXISTS(SELECT 1 FROM unsubscribe_attempts
        WHERE batch = (SELECT token FROM unsubscribe_batch WHERE id = 1) AND state = 'sending')""")
    abstract suspend fun hasInFlight(): Boolean

    @Query(
        """SELECT b.sim, b.total, b.status, b.stopReason, (SELECT COUNT(*) FROM unsubscribe_attempts a
            WHERE a.batch = b.token AND a.state IN ('sent', 'failed', 'uncertain', 'skipped')) AS finished
            FROM unsubscribe_batch b WHERE b.id = 1""",
    )
    abstract fun progress(): Flow<UnsubscribeProgress?>

    @Query("SELECT * FROM unsubscribe_attempts WHERE batch = :batch AND state = 'pending' ORDER BY `key` LIMIT 1")
    abstract suspend fun next(batch: String): UnsubscribeAttempt?

    @Query(
        """UPDATE unsubscribe_attempts SET state = 'sending', startedAt = :now, incomingThrough = :through
            WHERE `key` = :key AND state = 'pending'""",
    )
    abstract suspend fun begin(key: String, now: Long, through: Long): Int

    @Query("UPDATE unsubscribe_attempts SET state = 'skipped' WHERE `key` = :key AND state = 'pending'")
    abstract suspend fun skip(key: String)

    @Query("SELECT state FROM unsubscribe_attempts WHERE `key` = :key")
    abstract fun attemptState(key: String): Flow<String?>

    @Query(
        """UPDATE unsubscribe_attempts SET state = :state, sentResult = :result,
              confirmedAt = CASE WHEN :state = 'failed' THEN NULL ELSE confirmedAt END
            WHERE `key` = :key AND state IN ('sending', 'uncertain') AND sentResult IS NULL""",
    )
    protected abstract suspend fun storeSent(key: String, state: String, result: Int): Int

    @Query(
        """UPDATE unsubscribe_attempts SET delivered = :success
            WHERE `key` = :key AND state IN ('sending', 'uncertain', 'sent') AND delivered IS NULL""",
    )
    abstract suspend fun recordDelivery(key: String, success: Boolean)

    @Query(
        """UPDATE unsubscribe_attempts SET confirmedAt = :date WHERE confirmedAt IS NULL AND rowid = (
            SELECT rowid FROM unsubscribe_attempts WHERE sim = :sim AND recipient = :recipient
              AND state IN ('sending', 'sent', 'uncertain') AND :smsId > incomingThrough AND :date > startedAt
            ORDER BY startedAt DESC, rowid DESC LIMIT 1
        )""",
    )
    abstract suspend fun confirm(sim: Int, recipient: String, smsId: Long, date: Long)

    @Query("UPDATE unsubscribe_attempts SET state = 'uncertain' WHERE `key` = :key AND state = 'sending'")
    protected abstract suspend fun markUncertain(key: String): Int

    @Query(
        """UPDATE unsubscribe_batch SET status = 'stopped', stopReason = :reason WHERE status IN ('running', 'paused')
            AND token = (SELECT batch FROM unsubscribe_attempts WHERE `key` = :key)""",
    )
    protected abstract suspend fun stopForAttempt(key: String, reason: String)

    @Query("UPDATE unsubscribe_batch SET status = 'stopped', stopReason = :reason WHERE token = :batch AND status = 'running'")
    abstract suspend fun stop(batch: String, reason: String)

    @Query("UPDATE unsubscribe_batch SET status = :next WHERE token = :batch AND status = :previous")
    abstract suspend fun transition(batch: String, previous: String, next: String): Int

    @Query("DELETE FROM unsubscribe_attempts WHERE batch = :batch AND state = 'pending'")
    protected abstract suspend fun dropPending(batch: String)

    @Query(
        """UPDATE unsubscribe_batch SET status = 'cancelled'
            WHERE token = :batch AND status IN ('running', 'paused', 'stopped')""",
    )
    protected abstract suspend fun cancelBatch(batch: String): Int

    @Query(
        """UPDATE unsubscribe_batch SET status = 'complete' WHERE status IN ('running', 'paused') AND NOT EXISTS (
              SELECT 1 FROM unsubscribe_attempts WHERE batch = token AND state IN ('pending', 'sending')
            )""",
    )
    abstract suspend fun finishDrained(): Int

    @Query(
        """UPDATE unsubscribe_attempts SET state = 'uncertain'
            WHERE batch = (SELECT token FROM unsubscribe_batch WHERE id = 1) AND state = 'sending'""",
    )
    protected abstract suspend fun recoverAttempts()

    @Query(
        """UPDATE unsubscribe_batch SET status = 'stopped', stopReason = 'uncertain'
            WHERE status IN ('running', 'paused') AND EXISTS (
              SELECT 1 FROM unsubscribe_attempts WHERE batch = token AND state = 'sending'
            )""",
    )
    protected abstract suspend fun stopInterrupted()

    @Query("UPDATE unsubscribe_batch SET status = 'paused' WHERE status = 'running'")
    protected abstract suspend fun pauseInterrupted()

    @Transaction
    open suspend fun recover() {
        stopInterrupted()
        recoverAttempts()
        finishDrained()
        pauseInterrupted()
    }

    @Transaction
    open suspend fun recordSent(key: String, state: String, result: Int, stop: String?) {
        if (storeSent(key, state, result) == 1 && stop != null) stopForAttempt(key, stop)
    }

    @Transaction
    open suspend fun uncertain(key: String) {
        if (markUncertain(key) == 1) stopForAttempt(key, "uncertain")
    }

    @Transaction
    open suspend fun cancel(batch: String): Boolean {
        if (cancelBatch(batch) != 1) return false
        dropPending(batch)
        return true
    }
}
