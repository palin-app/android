package org.persiansms.app.data.sms

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "palay_learning")
internal data class PalinLearningState(
    @PrimaryKey val id: Int = 1,
    val revision: Long = 0,
    val trainedRevision: Long = -1,
    val baseVersion: String = "",
    val baseHash: String = "",
    val featureVersion: Int = 0,
    val adaptiveVersion: Int = 0,
    val weights: ByteArray? = null,
    val effective: Int = 0,
    val trainedAt: Long? = null,
    val indexedThrough: Long = 0,
)

@Entity(tableName = "palay_feedback", indices = [Index(value = ["smsId", "smsDate", "fingerprint", "active"])])
internal data class PalinFeedback(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val smsId: Long,
    val smsDate: Long,
    val fingerprint: String,
    val spam: Boolean,
    val reviewedAt: Long,
    val active: Boolean = true,
    val previousId: Long? = null,
    val before: String? = null,
    val family: Int = 0,
    val sample: String? = null,
    val vector: ByteArray? = null,
    val featureSpace: String? = null,
)

internal data class PalinFeedbackStats(val positive: Int, val negative: Int, val atCapacity: Boolean)

internal data class PalinLearningSummary(
    val revision: Long,
    val trainedRevision: Long,
    val effective: Int,
    val trainedAt: Long?,
)

@Entity(tableName = "palay_decision")
internal data class PalinDecisionRecord(
    @PrimaryKey val smsId: Long,
    val smsDate: Long,
    val fingerprint: String,
    val category: String,
    val baseSpam: Boolean,
    val finalSpam: Boolean,
    val baseProbability: Double,
    val adaptiveDelta: Double,
    val reason: String,
    val guard: String,
    val origin: String,
    val influenced: Boolean,
    val baseVersion: String,
    val baseHash: String,
    val routingVersion: Int,
)

@Entity(
    tableName = "palay_candidate",
    primaryKeys = ["matchKey", "smsId"],
    indices = [Index(value = ["smsId"]), Index(value = ["pending", "smsId"])],
)
internal data class PalinCandidate(val matchKey: String, val smsId: Long, val pending: Boolean = false)

@Entity(tableName = "palin_sender_scan", indices = [Index(value = ["sender"], unique = true)])
internal data class PalinSenderScan(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sender: String,
    val enabled: Boolean,
    val afterId: Long = 0,
    val throughId: Long? = null,
)

@Entity(tableName = "palin_sender_sample", indices = [Index(value = ["sender"]), Index(value = ["sample", "smsId"])])
internal data class PalinSenderSample(
    @PrimaryKey val smsId: Long,
    val smsDate: Long,
    val sender: String,
    val sample: String? = null,
    val vector: ByteArray? = null,
)

internal data class PalinSenderPattern(val sample: String, val vector: ByteArray)

@Dao
internal abstract class PalinLearningDao {
    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    abstract suspend fun scheduleSender(scan: PalinSenderScan)

    @Query("SELECT * FROM palin_sender_scan ORDER BY enabled, id LIMIT 1")
    abstract suspend fun nextSenderScan(): PalinSenderScan?

    @Query("SELECT * FROM palin_sender_scan WHERE id = :id")
    abstract suspend fun senderScan(id: Long): PalinSenderScan?

    @Query("UPDATE palin_sender_scan SET afterId = :after, throughId = :through WHERE id = :id")
    abstract suspend fun advanceSenderScan(id: Long, after: Long, through: Long)

    @Query("DELETE FROM palin_sender_scan WHERE id = :id")
    abstract suspend fun finishSenderScan(id: Long)

    @Upsert
    abstract suspend fun saveSenderSamples(samples: List<PalinSenderSample>)

    @Query("SELECT * FROM palin_sender_sample WHERE sample IS NULL ORDER BY smsId LIMIT :limit")
    abstract suspend fun pendingSenderSamples(limit: Int): List<PalinSenderSample>

    @Query("SELECT * FROM palin_sender_sample WHERE sample IS NULL AND smsId IN (:ids)")
    abstract suspend fun pendingSenderSamples(ids: List<Long>): List<PalinSenderSample>

    @Query("SELECT EXISTS(SELECT 1 FROM palin_sender_sample WHERE smsId IN (:ids))")
    abstract suspend fun hasSenderSamples(ids: List<Long>): Boolean

    @Query("DELETE FROM palin_sender_sample WHERE smsId IN (:ids)")
    abstract suspend fun removeSenderSamples(ids: List<Long>)

    @Query("DELETE FROM palin_sender_sample WHERE sender = :sender")
    abstract suspend fun removeSenderSamples(sender: String)

    @Query("DELETE FROM palin_sender_sample")
    abstract suspend fun clearSenderSamples()

    @Query("""SELECT s.sample, s.vector FROM palin_sender_sample s
        JOIN sms_spam_sender r ON r.sender = s.sender
        LEFT JOIN sms_feedback f ON f.smsId = s.smsId
        LEFT JOIN sms_archive_override o ON o.smsId = s.smsId
        WHERE s.sample IS NOT NULL AND s.vector IS NOT NULL AND LENGTH(s.vector) >= 48
        AND (f.spam = 1 OR (f.spam IS NULL AND o.smsId IS NULL))
        GROUP BY s.sample ORDER BY MAX(s.smsId) DESC LIMIT :limit""")
    abstract suspend fun senderPatterns(limit: Int): List<PalinSenderPattern>

    @Query("SELECT * FROM palay_learning WHERE id = 1")
    abstract suspend fun state(): PalinLearningState?

    @Query("SELECT revision, trainedRevision, effective, trainedAt FROM palay_learning WHERE id = 1")
    abstract fun summary(): Flow<PalinLearningSummary?>

    @Upsert
    abstract suspend fun saveState(state: PalinLearningState)

    @Query("UPDATE palay_learning SET indexedThrough = :id WHERE id = 1")
    abstract suspend fun advanceIndex(id: Long)

    @Query("SELECT COUNT(*) FROM palay_feedback WHERE active")
    abstract suspend fun count(): Int

    @Query(
        """SELECT COUNT(CASE WHEN active AND spam THEN 1 END) AS positive,
            COUNT(CASE WHEN active AND NOT spam THEN 1 END) AS negative,
            COUNT(CASE WHEN active THEN 1 END) >= :limit AS atCapacity
            FROM palay_feedback""",
    )
    abstract fun feedbackStats(limit: Int): Flow<PalinFeedbackStats>

    @Query("SELECT COUNT(*) FROM palay_decision WHERE influenced")
    abstract fun influenced(): Flow<Int>

    @Query("SELECT * FROM palay_feedback WHERE active ORDER BY id DESC LIMIT :limit")
    abstract suspend fun feedback(limit: Int): List<PalinFeedback>

    @Query("SELECT * FROM palay_feedback WHERE active AND id < :before ORDER BY id DESC LIMIT :limit")
    abstract suspend fun feedbackPage(before: Long, limit: Int): List<PalinFeedback>

    @Query("SELECT * FROM palay_feedback WHERE active AND (featureSpace IS NULL OR featureSpace <> :space) AND id > :after ORDER BY id LIMIT :limit")
    abstract suspend fun pending(space: String, after: Long, limit: Int): List<PalinFeedback>

    @Query("SELECT * FROM palay_feedback WHERE id = :id")
    abstract suspend fun feedbackById(id: Long): PalinFeedback?

    @Query("SELECT * FROM palay_feedback WHERE smsId IN (:ids) AND active")
    abstract suspend fun activeFeedback(ids: List<Long>): List<PalinFeedback>

    @Query("SELECT * FROM palay_feedback WHERE smsId IN (:ids) AND (featureSpace IS NULL OR featureSpace <> :space)")
    abstract suspend fun missingFeatures(ids: List<Long>, space: String): List<PalinFeedback>

    @Insert
    abstract suspend fun insertFeedback(feedback: PalinFeedback)

    @Query("UPDATE palay_feedback SET active = :active WHERE id = :id")
    abstract suspend fun setActive(id: Long, active: Boolean)

    @Query("UPDATE palay_feedback SET active = 0, previousId = NULL WHERE id = :id")
    abstract suspend fun supersede(id: Long)

    @Query("UPDATE palay_feedback SET vector = :vector, sample = :sample, family = :family, featureSpace = :space WHERE id = :id")
    abstract suspend fun saveFeatures(id: Long, vector: ByteArray, sample: String, family: Int, space: String)

    @Query("UPDATE palay_feedback SET vector = NULL, sample = NULL, featureSpace = :space WHERE id = :id AND featureSpace IS NULL")
    abstract suspend fun markUnavailable(id: Long, space: String)

    @Query("DELETE FROM palay_feedback WHERE smsId = :smsId AND smsDate = :date AND fingerprint = :fingerprint")
    abstract suspend fun removeFeedback(smsId: Long, date: Long, fingerprint: String)

    @Query("DELETE FROM palay_feedback WHERE id = :id")
    abstract suspend fun deleteFeedback(id: Long)

    @Query("DELETE FROM palay_feedback")
    abstract suspend fun clearFeedback()

    @Query("SELECT * FROM palay_decision WHERE smsId IN (:ids)")
    abstract suspend fun decisions(ids: List<Long>): List<PalinDecisionRecord>

    @Upsert
    abstract suspend fun saveDecisions(rows: List<PalinDecisionRecord>)

    @Query("DELETE FROM palay_decision WHERE smsId IN (:ids)")
    abstract suspend fun clearDecisions(ids: List<Long>)

    @Query("DELETE FROM palay_decision WHERE smsId > :after AND smsId <= :through AND smsId NOT IN (:present)")
    abstract suspend fun pruneDecisions(after: Long, through: Long, present: List<Long>)

    @Query("UPDATE palay_decision SET influenced = 0 WHERE influenced")
    abstract suspend fun clearInfluence()

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    abstract suspend fun index(rows: List<PalinCandidate>)

    @Query("UPDATE palay_candidate SET pending = 1 WHERE matchKey IN (:keys)")
    abstract suspend fun enqueue(keys: List<String>)

    @Query("SELECT DISTINCT smsId FROM palay_candidate WHERE pending ORDER BY smsId LIMIT :limit")
    abstract suspend fun scheduled(limit: Int): List<Long>

    @Query("""SELECT DISTINCT c.smsId FROM palay_candidate c JOIN archive a ON a.smsId = c.smsId
        WHERE c.pending AND a.origin = 'learned' ORDER BY c.smsId LIMIT :limit""")
    abstract suspend fun scheduledLearned(limit: Int): List<Long>

    @Query("UPDATE palay_candidate SET pending = 0 WHERE smsId IN (:ids) AND pending")
    abstract suspend fun complete(ids: List<Long>)

    @Query("DELETE FROM palay_candidate WHERE smsId IN (:ids)")
    abstract suspend fun clearCandidates(ids: List<Long>)

    @Query("DELETE FROM palay_candidate WHERE smsId > :after AND smsId <= :through AND smsId NOT IN (:present)")
    abstract suspend fun pruneCandidates(after: Long, through: Long, present: List<Long>)
}
