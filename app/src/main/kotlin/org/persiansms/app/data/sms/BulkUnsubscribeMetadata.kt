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
)

@Entity(tableName = "unsubscribe_history", primaryKeys = ["recipient", "sim", "kind"])
internal data class UnsubscribeHistory(val recipient: String, val sim: Int, val kind: String)

@Entity(
    tableName = "unsubscribe_attempts",
    indices = [Index(value = ["sim", "recipient"], unique = true), Index(value = ["batch", "state", "key"])],
)
internal data class UnsubscribeAttempt(
    @PrimaryKey val key: String,
    val batch: String,
    val sim: Int,
    val recipient: String,
    val address: String,
    val messageCount: Long,
    val state: String = "pending",
    val startedAt: Long? = null,
    val incomingThrough: Long? = null,
    val sentResult: Int? = null,
    val delivered: Boolean? = null,
    val confirmedAt: Long? = null,
    val sourceKey: String? = null,
    val sourceId: Long? = null,
    val sourceDate: Long? = null,
    val reviewedThrough: Long? = null,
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
    val kind: String,
) {
    val selectable: Boolean get() = state == null && kind == "bulk"
    val individual: Boolean get() = state == null && kind == "individual"
}

@Dao
internal abstract class BulkUnsubscribeDao {
    @Query("DELETE FROM unsubscribe_candidates")
    abstract suspend fun clearCandidates()

    @Query("DELETE FROM unsubscribe_history")
    abstract suspend fun clearHistory()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun saveHistory(rows: List<UnsubscribeHistory>)

    @Query("SELECT recipient FROM unsubscribe_history WHERE recipient IN (:keys) AND sim = -1 AND kind = 'protected'")
    abstract suspend fun protectedKeys(keys: Set<String>): List<String>

    @Query(
        """UPDATE unsubscribe_candidates SET kind = 'protected' WHERE kind IN ('bulk', 'individual')
            AND EXISTS (SELECT 1 FROM unsubscribe_history h
              WHERE h.recipient IN (sourceKey, destinationKey) AND h.sim = -1 AND h.kind = 'protected')""",
    )
    abstract suspend fun excludeProtected()

    @Query(
        """UPDATE unsubscribe_candidates SET kind = 'outgoing' WHERE kind IN ('bulk', 'individual')
            AND (EXISTS (SELECT 1 FROM unsubscribe_history h
              WHERE h.recipient = destinationKey AND h.sim IN (-1, unsubscribe_candidates.sim) AND h.kind = 'outgoing')
              OR (destinationKey LIKE '+%' AND EXISTS (SELECT 1 FROM unsubscribe_attempts a
                WHERE a.recipient = '00' || SUBSTR(destinationKey, 2) AND a.sim = unsubscribe_candidates.sim)))""",
    )
    abstract suspend fun excludeOutgoing()

    @Query(
        """UPDATE unsubscribe_candidates SET kind = 'expired' WHERE kind IN ('bulk', 'individual')
            AND (sourceDate < :cutoff OR sourceDate > :now)""",
    )
    abstract suspend fun excludeExpired(cutoff: Long, now: Long)

    @Query("SELECT * FROM unsubscribe_candidates WHERE sim = :sim AND recipient IN (:recipients) ORDER BY recipient")
    abstract suspend fun candidates(sim: Int, recipients: Set<String>): List<UnsubscribeCandidate>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveCandidates(candidates: List<UnsubscribeCandidate>)

    @Query(
        """SELECT c.recipient, COALESCE(a.address, c.address) AS address, c.messageCount,
                   a.state, a.startedAt, a.delivered, a.confirmedAt, c.sourceAddress, c.sourceId, c.sourceDate,
                   c.spanStart, c.spanEnd, c.kind
            FROM unsubscribe_candidates c LEFT JOIN unsubscribe_attempts a
              ON a.sim = c.sim AND a.recipient = c.destinationKey
            WHERE c.sim = :sim AND c.recipient > :after
            UNION ALL
            SELECT a.recipient, a.address, a.messageCount, a.state, a.startedAt, a.delivered, a.confirmedAt,
                   NULL AS sourceAddress, NULL AS sourceId, NULL AS sourceDate, NULL AS spanStart, NULL AS spanEnd, 'history' AS kind
            FROM unsubscribe_attempts a WHERE a.sim = :sim AND a.recipient > :after
              AND NOT EXISTS (SELECT 1 FROM unsubscribe_candidates c WHERE c.sim = a.sim AND c.destinationKey = a.recipient)
            ORDER BY recipient LIMIT :limit""",
    )
    abstract fun review(sim: Int, after: String, limit: Int): Flow<List<UnsubscribeRecipient>>

    @Query("SELECT DISTINCT sim FROM unsubscribe_attempts ORDER BY sim")
    abstract fun attemptedSims(): Flow<List<Int>>

    @Query("SELECT recipient FROM unsubscribe_attempts WHERE sim = :sim AND recipient IN (:recipients)")
    abstract suspend fun reservedRecipients(sim: Int, recipients: Set<String>): List<String>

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
        """UPDATE unsubscribe_attempts SET confirmedAt = :date
            WHERE sim = :sim AND recipient = :recipient AND state IN ('sending', 'sent', 'uncertain')
              AND confirmedAt IS NULL AND :smsId > incomingThrough AND :date > startedAt""",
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
