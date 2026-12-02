package org.persiansms.app.data.sms

import androidx.room.Dao
import androidx.room.DatabaseView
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
    indices = [Index(value = ["sim", "destinationKey"]), Index(value = ["sim", "sourceKey"])],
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
    @ColumnInfo(defaultValue = "0") val recommended: Boolean = false,
)

internal data class UnsubscribeMatch(
    val sim: Int,
    val recipient: String,
    val sourceDate: Long,
    val sourceId: Long,
)

@Entity(tableName = "unsubscribe_scan_state")
internal data class UnsubscribeScanState(
    @PrimaryKey val id: Int = 1,
    val version: Int,
    val checkedAt: Long?,
    val salt: String,
)

@Entity(
    tableName = "unsubscribe_scan_rows",
    indices = [Index(value = ["sim", "recipient", "outgoing", "date"])],
)
internal data class UnsubscribeScanRow(
    @PrimaryKey val id: Long,
    val fingerprint: String,
    val sim: Int,
    val recipient: String,
    val date: Long,
    val outgoing: Boolean,
    val promotional: Boolean,
    val standalonePromotion: Boolean,
    val other: Boolean,
    val matching: Boolean,
    val rawSenderHash: String?,
)

@Entity(
    tableName = "unsubscribe_scan_instructions",
    primaryKeys = ["sim", "recipient", "sourceDate", "sourceId"],
    indices = [Index(value = ["sourceId"])],
)
internal data class UnsubscribeScanInstruction(@androidx.room.Embedded val candidate: UnsubscribeCandidate)

internal data class UnsubscribeScanTotals(val scanned: Int, val matching: Int, val rawSenders: Int)

@Entity(tableName = "unsubscribe_sender_evidence", primaryKeys = ["sim", "recipient"])
internal data class UnsubscribeSenderEvidence(
    val sim: Int,
    val recipient: String,
    val promotional: Boolean,
    val other: Boolean,
    val latestPromotion: Long? = null,
)

@Entity(tableName = "unsubscribe_provider_sends", primaryKeys = ["sim", "recipient"])
internal data class UnsubscribeProviderSend(val sim: Int, val recipient: String, val date: Long)

private const val UNSUBSCRIBE_BOUNDARY = """SELECT MAX(date) FROM (
    SELECT MAX(date) AS date FROM unsubscribe_provider_sends WHERE recipient = :recipient AND sim IN (:sim, -1)
    UNION ALL SELECT MAX(COALESCE(sentAt, startedAt)) FROM unsubscribe_attempts
      WHERE recipient = :recipient AND sim IN (:sim, -1) AND state IN ('sent', 'uncertain', 'sending')
)"""

internal const val UNSUBSCRIBE_ELIGIBLE_QUERY =
    "SELECT c.* FROM unsubscribe_candidates c JOIN unsubscribe_sender_evidence e ON e.sim = c.sim AND e.recipient = c.sourceKey " +
        "WHERE e.promotional = 1 AND (c.destinationKey IS NULL OR COALESCE(e.latestPromotion, -1) > COALESCE((" +
        "SELECT MAX(p.date) FROM unsubscribe_provider_sends p WHERE p.recipient = c.destinationKey AND p.sim IN (c.sim, -1)), -2)) " +
        "AND (c.destinationKey IS NULL OR COALESCE(e.latestPromotion, -1) > COALESCE((" +
        "SELECT MAX(COALESCE(a.sentAt, a.startedAt)) FROM unsubscribe_attempts a WHERE a.recipient = c.destinationKey " +
        "AND a.sim IN (c.sim, -1) AND a.state IN ('sent', 'uncertain', 'sending')), -2))"

@DatabaseView(
    UNSUBSCRIBE_ELIGIBLE_QUERY,
    viewName = "unsubscribe_eligible_candidates",
)
internal data class UnsubscribeEligibleCandidate(@androidx.room.Embedded val candidate: UnsubscribeCandidate)

@Entity(
    tableName = "unsubscribe_attempts",
    indices = [
        Index(value = ["sim", "recipient"]),
        Index(value = ["sourceSim", "recipient"]),
        Index(value = ["batch", "sim", "recipient"], unique = true),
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
    val sentAt: Long? = null,
    val incomingThrough: Long? = null,
    val sentResult: Int? = null,
    val delivered: Boolean? = null,
    val confirmedAt: Long? = null,
    val sourceKey: String? = null,
    val sourceId: Long? = null,
    val sourceDate: Long? = null,
    val simSlot: Int? = null,
    val simCardId: Int? = null,
    @ColumnInfo(defaultValue = "'bulk'") val kind: String = "bulk",
)

@Entity(tableName = "unsubscribe_batch")
internal data class UnsubscribeBatch(
    @PrimaryKey val id: Int = 1,
    val token: String,
    val total: Int,
    val status: String = "running",
    val stopReason: String? = null,
)

internal data class UnsubscribeProgress(
    val token: String,
    val total: Int,
    val status: String,
    val stopReason: String?,
    val finished: Int,
    val sent: Int,
    val failed: Int,
    val uncertain: Int,
    val inFlight: Int,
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
    val sourceSim: Int,
    val destinationKey: String?,
    val lastAttemptSim: Int?,
    val kind: String,
) {
    val selectable: Boolean get() = kind == "bulk"
    val individual: Boolean get() = kind == "individual"
    val key: UnsubscribeSource get() = UnsubscribeSource(sourceSim, recipient)

    fun latestMatch(): UnsubscribeMatch? {
        val date = sourceDate ?: return null
        val id = sourceId ?: return null
        return UnsubscribeMatch(sourceSim, recipient, date, id)
    }

    fun selection(): UnsubscribeSelection? = destinationKey?.let {
        UnsubscribeSelection(sourceSim, recipient, it, address, recommended = false, kind = kind)
    }
}

internal data class UnsubscribeSource(val sim: Int, val recipient: String)

internal data class UnsubscribeSelection(
    val sourceSim: Int,
    val recipient: String,
    val destinationKey: String,
    val address: String,
    val recommended: Boolean,
    val kind: String,
) {
    val key: UnsubscribeSource get() = UnsubscribeSource(sourceSim, recipient)
}

internal data class UnsubscribeRecipientCount(val sourceSim: Int, val kind: String, val total: Int)

private const val SELECTION_CATALOG =
    """SELECT sim AS sourceSim, recipient, destinationKey, address, recommended, kind FROM unsubscribe_eligible_candidates
        WHERE kind IN ('bulk', 'individual') AND destinationKey IS NOT NULL ORDER BY sim, recipient"""

@Dao
internal abstract class BulkUnsubscribeDao {
    @Query("DELETE FROM unsubscribe_candidates")
    abstract suspend fun clearCandidates()

    @Query("DELETE FROM unsubscribe_scan_instructions")
    abstract suspend fun clearMatches()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveInstructions(matches: List<UnsubscribeScanInstruction>)

    @Query(
        """SELECT sim, recipient, sourceDate, sourceId FROM unsubscribe_scan_instructions WHERE sim = :sim AND recipient = :recipient
            AND sourceDate <= :beforeDate AND (sourceDate < :beforeDate OR sourceId < :beforeId)
            ORDER BY sourceDate DESC, sourceId DESC LIMIT :limit""",
    )
    abstract suspend fun matches(sim: Int, recipient: String, beforeDate: Long, beforeId: Long, limit: Int): List<UnsubscribeMatch>

    @Query("SELECT * FROM unsubscribe_scan_state WHERE id = 1")
    abstract suspend fun scanState(): UnsubscribeScanState?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveScanState(state: UnsubscribeScanState)

    @Query("SELECT * FROM unsubscribe_scan_rows WHERE id IN (:ids)")
    abstract suspend fun scanRows(ids: List<Long>): List<UnsubscribeScanRow>

    @Query("SELECT * FROM unsubscribe_scan_rows WHERE id > :after AND id <= :through ORDER BY id LIMIT :limit")
    abstract suspend fun scanRowsInRange(after: Long, through: Long, limit: Int): List<UnsubscribeScanRow>

    @Query("SELECT sim, recipient FROM unsubscribe_scan_instructions WHERE sourceId IN (:ids)")
    abstract suspend fun instructionKeys(ids: List<Long>): List<UnsubscribeSource>

    @Query("SELECT * FROM unsubscribe_scan_instructions WHERE sourceId IN (:ids)")
    abstract suspend fun indexedInstructions(ids: List<Long>): List<UnsubscribeScanInstruction>

    @Query("DELETE FROM unsubscribe_scan_rows WHERE id IN (:ids)")
    abstract suspend fun deleteScanRows(ids: List<Long>)

    @Query("DELETE FROM unsubscribe_scan_instructions WHERE sourceId IN (:ids)")
    abstract suspend fun deleteInstructions(ids: List<Long>)

    @Query("DELETE FROM unsubscribe_scan_rows")
    abstract suspend fun clearScanRows()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveScanRows(rows: List<UnsubscribeScanRow>)

    @Query("""SELECT COUNT(*) AS scanned, COUNT(CASE WHEN matching THEN 1 END) AS matching,
        COUNT(DISTINCT rawSenderHash) AS rawSenders FROM unsubscribe_scan_rows WHERE outgoing = 0""")
    abstract suspend fun scanTotals(): UnsubscribeScanTotals

    @Query("DELETE FROM unsubscribe_sender_evidence WHERE sim = :sim AND recipient IN (:keys)")
    abstract suspend fun deleteEvidence(sim: Int, keys: Set<String>)

    @Query("""INSERT OR REPLACE INTO unsubscribe_sender_evidence (sim, recipient, promotional, other, latestPromotion)
        SELECT sim, recipient, MAX(promotional), MAX(other), MAX(CASE WHEN standalonePromotion THEN date END)
        FROM unsubscribe_scan_rows WHERE sim = :sim AND recipient IN (:keys) AND outgoing = 0 GROUP BY recipient""")
    abstract suspend fun rebuildEvidence(sim: Int, keys: Set<String>)

    @Query("DELETE FROM unsubscribe_provider_sends WHERE sim = :sim AND recipient IN (:keys)")
    abstract suspend fun deleteProviderSends(sim: Int, keys: Set<String>)

    @Query("""INSERT OR REPLACE INTO unsubscribe_provider_sends (sim, recipient, date)
        SELECT sim, recipient, MAX(date) FROM unsubscribe_scan_rows
        WHERE sim = :sim AND recipient IN (:keys) AND outgoing = 1 GROUP BY recipient""")
    abstract suspend fun rebuildProviderSends(sim: Int, keys: Set<String>)

    @Query("DELETE FROM unsubscribe_candidates WHERE sim = :sim AND recipient IN (:keys)")
    abstract suspend fun deleteCandidates(sim: Int, keys: Set<String>)

    @Query("""INSERT OR REPLACE INTO unsubscribe_candidates (sim, recipient, address, messageCount, destinationKey,
        sourceKey, sourceAddress, sourceId, sourceDate, spanStart, spanEnd, kind, recommended)
        SELECT i.sim, i.recipient, i.address, totals.amount, i.destinationKey, i.sourceKey, i.sourceAddress,
            i.sourceId, i.sourceDate, i.spanStart, i.spanEnd, i.kind, 0
        FROM (SELECT recipient, COUNT(*) AS amount FROM unsubscribe_scan_instructions
            WHERE sim = :sim AND recipient IN (:keys) GROUP BY recipient) totals
        JOIN unsubscribe_scan_instructions i ON i.rowid = (
            SELECT s.rowid FROM unsubscribe_scan_instructions s WHERE s.sim = :sim AND s.recipient = totals.recipient
            ORDER BY s.sourceDate DESC, s.sourceId DESC LIMIT 1
        )""")
    abstract suspend fun rebuildCandidates(sim: Int, keys: Set<String>)

    @Query("""UPDATE unsubscribe_candidates SET recommended = CASE WHEN kind = 'bulk' AND EXISTS (
        SELECT 1 FROM unsubscribe_sender_evidence e WHERE e.sim = :sim AND e.recipient = sourceKey
        AND e.promotional = 1 AND e.other = 0) THEN 1 ELSE 0 END WHERE sim = :sim AND sourceKey IN (:keys)""")
    abstract suspend fun refreshRecommendations(sim: Int, keys: Set<String>)

    @Query("DELETE FROM unsubscribe_sender_evidence")
    abstract suspend fun clearSenderEvidence()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveSenderEvidence(rows: List<UnsubscribeSenderEvidence>)

    @Query("SELECT * FROM unsubscribe_sender_evidence WHERE sim = :sim AND recipient IN (:keys)")
    abstract suspend fun senderEvidence(sim: Int, keys: Set<String>): List<UnsubscribeSenderEvidence>

    @Query("DELETE FROM unsubscribe_provider_sends")
    abstract suspend fun clearProviderSends()

    @Query("""INSERT OR REPLACE INTO unsubscribe_provider_sends (sim, recipient, date)
        SELECT :sim, :recipient, :date WHERE NOT EXISTS (SELECT 1 FROM unsubscribe_provider_sends
            WHERE sim = :sim AND recipient = :recipient AND date >= :date)""")
    abstract suspend fun saveProviderSend(sim: Int, recipient: String, date: Long)

    @Query(UNSUBSCRIBE_BOUNDARY)
    abstract suspend fun unsubscribeBoundary(sim: Int, recipient: String): Long?

    @Query(
        """UPDATE unsubscribe_candidates SET recommended = CASE WHEN kind = 'bulk' AND EXISTS (
            SELECT 1 FROM unsubscribe_sender_evidence e WHERE e.sim = unsubscribe_candidates.sim
                AND e.recipient = sourceKey AND e.promotional = 1 AND e.other = 0
        ) THEN 1 ELSE 0 END""",
    )
    abstract suspend fun recommendPromotionalCandidates()

    @Query("SELECT * FROM unsubscribe_candidates WHERE sim = :sim AND recipient IN (:recipients) ORDER BY recipient")
    abstract suspend fun candidates(sim: Int, recipients: Set<String>): List<UnsubscribeCandidate>

    @Query("SELECT * FROM unsubscribe_eligible_candidates WHERE sim = :sim AND recipient IN (:recipients) ORDER BY recipient")
    abstract suspend fun eligibleCandidates(sim: Int, recipients: Set<String>): List<UnsubscribeCandidate>

    @Query(SELECTION_CATALOG)
    abstract suspend fun selectionCatalog(): List<UnsubscribeSelection>

    @Query(SELECTION_CATALOG)
    abstract fun observeSelectionCatalog(): Flow<List<UnsubscribeSelection>>

    @Query(
        """SELECT sourceSim, CASE priority WHEN 0 THEN 'bulk' WHEN 1 THEN 'individual' WHEN 2 THEN 'ambiguous'
                     WHEN 3 THEN 'no_reply' ELSE 'invalid' END AS kind, COUNT(*) AS total
            FROM (
                SELECT c.sim AS sourceSim, MIN(CASE c.kind WHEN 'bulk' THEN 0 WHEN 'individual' THEN 1 WHEN 'ambiguous' THEN 2
                             WHEN 'no_reply' THEN 3 ELSE 4 END) AS priority
                FROM unsubscribe_eligible_candidates c
                WHERE c.kind <> 'alternative'
                GROUP BY c.sim, COALESCE(c.destinationKey, NULLIF(c.sourceKey, ''), NULLIF(c.sourceAddress, ''), c.recipient)
            ) GROUP BY sourceSim, priority ORDER BY sourceSim, priority""",
    )
    abstract fun recipientCounts(): Flow<List<UnsubscribeRecipientCount>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun saveCandidates(candidates: List<UnsubscribeCandidate>)

    @Query(
        """SELECT c.recipient, c.address, c.messageCount,
                   a.state, a.startedAt, a.delivered, a.confirmedAt, c.sourceAddress, c.sourceId, c.sourceDate,
                   c.spanStart, c.spanEnd, c.sim AS sourceSim, c.destinationKey, a.sim AS lastAttemptSim, c.kind
            FROM unsubscribe_eligible_candidates c LEFT JOIN unsubscribe_attempts a ON a.rowid = (
                SELECT h.rowid FROM unsubscribe_attempts h WHERE h.sourceSim = c.sim AND h.recipient = c.destinationKey
                ORDER BY h.rowid DESC LIMIT 1
            )
            WHERE (c.sim > :afterSim OR (c.sim = :afterSim AND c.recipient > :after))
              AND EXISTS (SELECT 1 FROM unsubscribe_sender_evidence e
                  WHERE e.sim = c.sim AND e.recipient = c.sourceKey AND e.promotional = 1)
            UNION ALL
            SELECT a.recipient, a.address, a.messageCount, a.state, a.startedAt, a.delivered, a.confirmedAt,
                   NULL AS sourceAddress, NULL AS sourceId, NULL AS sourceDate, NULL AS spanStart, NULL AS spanEnd,
                   a.sourceSim, NULL AS destinationKey, a.sim AS lastAttemptSim, 'history' AS kind
            FROM unsubscribe_attempts a WHERE (a.sourceSim > :afterSim OR (a.sourceSim = :afterSim AND a.recipient > :after))
              AND a.rowid = (SELECT h.rowid FROM unsubscribe_attempts h WHERE h.sourceSim = a.sourceSim AND h.recipient = a.recipient
                  ORDER BY h.rowid DESC LIMIT 1)
              AND NOT EXISTS (SELECT 1 FROM unsubscribe_candidates c WHERE c.sim = a.sourceSim AND c.destinationKey = a.recipient)
              AND NOT EXISTS (SELECT 1 FROM unsubscribe_sender_evidence e WHERE e.sim = a.sourceSim
                  AND e.recipient = COALESCE(a.sourceKey, a.recipient) AND e.promotional = 0)
            ORDER BY sourceSim, recipient LIMIT :limit""",
    )
    abstract fun review(afterSim: Int, after: String, limit: Int): Flow<List<UnsubscribeRecipient>>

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
        """SELECT b.token, b.total, b.status, b.stopReason,
            COUNT(CASE WHEN a.state IN ('sent', 'failed', 'uncertain', 'skipped') THEN 1 END) AS finished,
            COUNT(CASE WHEN a.state = 'sent' THEN 1 END) AS sent,
            COUNT(CASE WHEN a.state = 'failed' THEN 1 END) AS failed,
            COUNT(CASE WHEN a.state = 'uncertain' THEN 1 END) AS uncertain,
            COUNT(CASE WHEN a.state = 'sending' THEN 1 END) AS inFlight
            FROM unsubscribe_batch b LEFT JOIN unsubscribe_attempts a ON a.batch = b.token
            WHERE b.id = 1 GROUP BY b.id""",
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

    @Query("UPDATE unsubscribe_attempts SET state = 'skipped' WHERE `key` = :key AND state = 'sending' AND sentResult IS NULL")
    protected abstract suspend fun skipUnsubmitted(key: String)

    @Query("SELECT state FROM unsubscribe_attempts WHERE `key` = :key")
    abstract fun attemptState(key: String): Flow<String?>

    @Query(
        """UPDATE unsubscribe_attempts SET state = :state, sentResult = :result,
              sentAt = CASE WHEN :state = 'sent' THEN :now ELSE sentAt END,
              confirmedAt = CASE WHEN :state = 'failed' THEN NULL ELSE confirmedAt END
            WHERE `key` = :key AND state IN ('sending', 'uncertain') AND sentResult IS NULL""",
    )
    protected abstract suspend fun storeSent(key: String, state: String, result: Int, now: Long): Int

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

    @Query("UPDATE unsubscribe_batch SET status = 'stopped', stopReason = :reason WHERE token = :batch AND status IN ('running', 'paused')")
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
        if (storeSent(key, state, result, System.currentTimeMillis()) == 1 && stop != null) stopForAttempt(key, stop)
    }

    @Transaction
    open suspend fun uncertain(key: String) {
        if (markUncertain(key) == 1) stopForAttempt(key, "uncertain")
    }

    @Transaction
    open suspend fun stopForSimChange(key: String) {
        skipUnsubmitted(key)
        stopForAttempt(key, "sim_changed")
    }

    @Transaction
    open suspend fun cancel(batch: String): Boolean {
        if (cancelBatch(batch) != 1) return false
        dropPending(batch)
        return true
    }
}
