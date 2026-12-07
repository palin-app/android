package org.persiansms.app.data.sms

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.DatabaseView
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.ClassificationConfidence
import org.persiansms.app.sms.classification.ClassificationDecision
import org.persiansms.app.sms.classification.OfflineMessageClassifier

@Entity(tableName = "sms_classification", indices = [Index(value = ["version", "smsId"])])
internal data class SmsClassification(
    @PrimaryKey val smsId: Long,
    val classification: Classification,
    @ColumnInfo(defaultValue = "0") val version: Int,
    @ColumnInfo(defaultValue = "'LIMITED'") val confidence: ClassificationConfidence,
    @ColumnInfo(defaultValue = "''") val reasons: String,
    @ColumnInfo(defaultValue = "0") val protection: Int,
) {
    constructor(id: Long, decision: ClassificationDecision, version: Int = OfflineMessageClassifier.VERSION) : this(
        id,
        decision.classification,
        version,
        decision.confidence,
        decision.reasons.joinToString(",") { it.storedCode ?: it.name },
        decision.protection.sumOf { it.mask },
    )
}

@Entity(tableName = "sms_feedback")
internal data class SmsFeedback(
    @PrimaryKey val smsId: Long,
    val category: Classification?,
    val spam: Boolean?,
    val reviewedAt: Long,
    val predictionAtReview: Classification,
    val versionAtReview: Int,
)

@Entity(tableName = "sms_archive_override")
internal data class SmsArchiveOverride(@PrimaryKey val smsId: Long)

internal enum class ScanStatus { RUNNING, PAUSED, CANCELLED, COMPLETE, FAILED }

@Entity(tableName = "sms_scan")
internal data class SmsScan(
    @PrimaryKey val id: Int = 1,
    val version: Int,
    val status: ScanStatus = ScanStatus.RUNNING,
    val upperId: Long,
    val lastId: Long = 0,
    val processed: Int = 0,
    val elapsedMillis: Long = 0,
    val lastCompletedAt: Long? = null,
    val ruleUpdateFrom: Int? = null,
    val addedToSpam: Int? = null,
)

internal const val CLASSIFICATION_REVIEW_QUERY =
    """SELECT p.smsId, p.classification AS prediction, p.version, p.confidence, p.reasons, p.protection,
        CASE
            WHEN f.category IS NOT NULL THEN f.category
            WHEN f.spam = 1 THEN 'PROMOTION'
            WHEN f.spam = 0 AND p.classification = 'PROMOTION' THEN 'UNKNOWN'
            WHEN p.classification = 'POSSIBLE_AUTHENTICATION' THEN 'AUTHENTICATION'
            ELSE p.classification
        END AS category,
        f.category AS correctedCategory, f.spam, f.smsId IS NOT NULL AS reviewed, a.smsId IS NOT NULL AS archived,
        CASE
            WHEN f.smsId IS NOT NULL THEN 0
            WHEN p.protection != 0 THEN 3
            WHEN p.confidence = 'LIMITED' THEN 2
            ELSE 1
        END AS priority
    FROM sms_classification p
    LEFT JOIN sms_feedback f ON p.smsId = f.smsId
    LEFT JOIN archive a ON p.smsId = a.smsId"""

@DatabaseView(viewName = "sms_review", value = CLASSIFICATION_REVIEW_QUERY)
internal data class SmsReview(
    val smsId: Long,
    val prediction: Classification,
    val version: Int,
    val confidence: ClassificationConfidence,
    val reasons: String,
    val protection: Int,
    val category: Classification,
    val correctedCategory: Classification?,
    val spam: Boolean?,
    val reviewed: Boolean,
    val archived: Boolean,
    val priority: Int,
)

@Dao
internal abstract class ClassificationDao {
    @Query("SELECT * FROM sms_scan WHERE id = 1")
    abstract fun observeScan(): Flow<SmsScan?>

    @Query("SELECT * FROM sms_scan WHERE id = 1")
    abstract suspend fun scan(): SmsScan?

    @Upsert
    abstract suspend fun saveScan(scan: SmsScan)

    @Query("SELECT MAX(smsId) FROM sms_classification")
    abstract suspend fun latestPredictionId(): Long?

    @Query("SELECT * FROM sms_classification WHERE smsId IN (:ids)")
    abstract suspend fun predictions(ids: List<Long>): List<SmsClassification>

    @Query(
        """SELECT p.smsId FROM sms_classification p WHERE p.smsId IN (:ids) AND p.version = :version
            AND p.classification = 'PROMOTION' AND p.confidence = 'HIGH' AND p.protection = 0
            AND NOT EXISTS(SELECT 1 FROM archive a WHERE a.smsId = p.smsId)
            AND NOT EXISTS(SELECT 1 FROM sms_archive_override o WHERE o.smsId = p.smsId)
            AND NOT EXISTS(SELECT 1 FROM sms_feedback f WHERE f.smsId = p.smsId
                AND (:allowReviewedPromotion = 0 OR f.spam IS NOT NULL OR f.category <> 'PROMOTION'))""",
    )
    abstract suspend fun automaticArchiveCandidates(ids: List<Long>, version: Int, allowReviewedPromotion: Boolean = true): List<Long>

    @Query(
        """SELECT a.smsId FROM archive a
            WHERE a.smsId IN (:ids) AND a.origin IN ('built_in', 'learned') AND a.smsDate IS NOT NULL
            AND NOT EXISTS (SELECT 1 FROM sms_feedback f WHERE f.smsId = a.smsId)
            AND NOT EXISTS (SELECT 1 FROM sms_archive_override o WHERE o.smsId = a.smsId)""",
    )
    abstract suspend fun restorableAutomaticArchives(ids: List<Long>): List<Long>

    @Query(
        """SELECT a.smsId FROM archive a JOIN sms_classification p ON p.smsId = a.smsId
            WHERE a.smsId IN (:ids) AND a.origin IN ('built_in', 'learned')
            AND a.smsDate IS NOT NULL AND p.version = :version AND p.protection != 0
            AND NOT EXISTS (SELECT 1 FROM sms_feedback f WHERE f.smsId = a.smsId AND f.spam IS NOT NULL)
            AND NOT EXISTS (SELECT 1 FROM sms_archive_override o WHERE o.smsId = a.smsId)""",
    )
    abstract suspend fun protectedAutomaticArchives(ids: List<Long>, version: Int): List<Long>

    @Query(
        """SELECT a.smsId FROM archive a WHERE a.smsId IN (:ids) AND a.origin = 'built_in' AND a.smsDate IS NOT NULL
            AND NOT EXISTS (SELECT 1 FROM sms_feedback f WHERE f.smsId = a.smsId AND f.spam IS NOT NULL)
            AND NOT EXISTS (SELECT 1 FROM sms_archive_override o WHERE o.smsId = a.smsId)""",
    )
    abstract suspend fun builtInArchivesForReclassification(ids: List<Long>): List<Long>

    @Query(
        """SELECT a.smsId FROM archive a WHERE a.smsId IN (:ids) AND a.origin = 'learned' AND a.smsDate IS NOT NULL
            AND NOT EXISTS (SELECT 1 FROM sms_feedback f WHERE f.smsId = a.smsId AND f.spam IS NOT NULL)
            AND NOT EXISTS (SELECT 1 FROM sms_archive_override o WHERE o.smsId = a.smsId)""",
    )
    abstract suspend fun learnedArchivesForReclassification(ids: List<Long>): List<Long>

    @Upsert
    protected abstract suspend fun savePredictions(rows: List<SmsClassification>)

    @Query("DELETE FROM sms_classification WHERE smsId > :start AND smsId <= :end AND smsId NOT IN (:present)")
    protected abstract suspend fun prunePredictions(start: Long, end: Long, present: List<Long>)

    @Transaction
    open suspend fun saveBatch(scan: SmsScan, previousId: Long, present: List<Long>, batch: List<SmsClassification>) {
        saveHistoryPredictions(scan.lastId, previousId, present, batch)
        saveScan(scan)
    }

    suspend fun saveHistoryPredictions(lastId: Long, previousId: Long, present: List<Long>, batch: List<SmsClassification>) {
        if (present.size.toLong() != lastId - previousId) {
            prunePredictions(previousId, lastId, present.ifEmpty { listOf(0L) })
        }
        if (batch.isNotEmpty()) {
            val ids = if (batch.size == present.size) present else batch.map(SmsClassification::smsId)
            val stored = predictions(ids).associateBy(SmsClassification::smsId)
            val changed = batch.filter { stored[it.smsId] != it }
            if (changed.isNotEmpty()) savePredictions(changed)
        }
    }
}
