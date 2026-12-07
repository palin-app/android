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
internal data class PalayLearningState(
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
internal data class PalayFeedback(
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

internal data class PalayFeedbackStats(val positive: Int, val negative: Int, val atCapacity: Boolean)

internal data class PalayLearningSummary(
    val revision: Long,
    val trainedRevision: Long,
    val effective: Int,
    val trainedAt: Long?,
)

@Entity(tableName = "palay_decision")
internal data class PalayDecisionRecord(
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
internal data class PalayCandidate(val matchKey: String, val smsId: Long, val pending: Boolean = false)

@Dao
internal abstract class PalayLearningDao {
    @Query("SELECT * FROM palay_learning WHERE id = 1")
    abstract suspend fun state(): PalayLearningState?

    @Query("SELECT revision, trainedRevision, effective, trainedAt FROM palay_learning WHERE id = 1")
    abstract fun summary(): Flow<PalayLearningSummary?>

    @Upsert
    abstract suspend fun saveState(state: PalayLearningState)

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
    abstract fun feedbackStats(limit: Int): Flow<PalayFeedbackStats>

    @Query("SELECT COUNT(*) FROM palay_decision WHERE influenced")
    abstract fun influenced(): Flow<Int>

    @Query("SELECT * FROM palay_feedback WHERE active ORDER BY id DESC LIMIT :limit")
    abstract suspend fun feedback(limit: Int): List<PalayFeedback>

    @Query("SELECT * FROM palay_feedback WHERE active AND id < :before ORDER BY id DESC LIMIT :limit")
    abstract suspend fun feedbackPage(before: Long, limit: Int): List<PalayFeedback>

    @Query("SELECT * FROM palay_feedback WHERE active AND (featureSpace IS NULL OR featureSpace <> :space) AND id > :after ORDER BY id LIMIT :limit")
    abstract suspend fun pending(space: String, after: Long, limit: Int): List<PalayFeedback>

    @Query("SELECT * FROM palay_feedback WHERE id = :id")
    abstract suspend fun feedbackById(id: Long): PalayFeedback?

    @Query("SELECT * FROM palay_feedback WHERE smsId IN (:ids) AND active")
    abstract suspend fun activeFeedback(ids: List<Long>): List<PalayFeedback>

    @Insert
    abstract suspend fun insertFeedback(feedback: PalayFeedback)

    @Query("UPDATE palay_feedback SET active = :active WHERE id = :id")
    abstract suspend fun setActive(id: Long, active: Boolean)

    @Query("UPDATE palay_feedback SET active = 0, previousId = NULL WHERE id = :id")
    abstract suspend fun supersede(id: Long)

    @Query("UPDATE palay_feedback SET vector = :vector, sample = :sample, family = :family, featureSpace = :space WHERE id = :id")
    abstract suspend fun saveFeatures(id: Long, vector: ByteArray, sample: String, family: Int, space: String)

    @Query("UPDATE palay_feedback SET vector = NULL, sample = NULL, featureSpace = :space WHERE id = :id")
    abstract suspend fun markUnavailable(id: Long, space: String)

    @Query("DELETE FROM palay_feedback WHERE smsId = :smsId AND smsDate = :date AND fingerprint = :fingerprint")
    abstract suspend fun removeFeedback(smsId: Long, date: Long, fingerprint: String)

    @Query("DELETE FROM palay_feedback WHERE id = :id")
    abstract suspend fun deleteFeedback(id: Long)

    @Query("DELETE FROM palay_feedback")
    abstract suspend fun clearFeedback()

    @Query("SELECT * FROM palay_decision WHERE smsId IN (:ids)")
    abstract suspend fun decisions(ids: List<Long>): List<PalayDecisionRecord>

    @Upsert
    abstract suspend fun saveDecisions(rows: List<PalayDecisionRecord>)

    @Query("DELETE FROM palay_decision WHERE smsId IN (:ids)")
    abstract suspend fun clearDecisions(ids: List<Long>)

    @Query("DELETE FROM palay_decision WHERE smsId > :after AND smsId <= :through AND smsId NOT IN (:present)")
    abstract suspend fun pruneDecisions(after: Long, through: Long, present: List<Long>)

    @Query("UPDATE palay_decision SET influenced = 0 WHERE influenced")
    abstract suspend fun clearInfluence()

    @Insert(onConflict = androidx.room.OnConflictStrategy.IGNORE)
    abstract suspend fun index(rows: List<PalayCandidate>)

    @Query("UPDATE palay_candidate SET pending = 1 WHERE matchKey IN (:keys)")
    abstract suspend fun enqueue(keys: List<String>)

    @Query("SELECT DISTINCT smsId FROM palay_candidate WHERE pending ORDER BY smsId LIMIT :limit")
    abstract suspend fun scheduled(limit: Int): List<Long>

    @Query("UPDATE palay_candidate SET pending = 0 WHERE smsId IN (:ids) AND pending")
    abstract suspend fun complete(ids: List<Long>)

    @Query("DELETE FROM palay_candidate WHERE smsId IN (:ids)")
    abstract suspend fun clearCandidates(ids: List<Long>)

    @Query("DELETE FROM palay_candidate WHERE smsId > :after AND smsId <= :through AND smsId NOT IN (:present)")
    abstract suspend fun pruneCandidates(after: Long, through: Long, present: List<Long>)
}
