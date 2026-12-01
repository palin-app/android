package org.persiansms.app.data.sms

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.DatabaseView
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.Index
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow
import org.persiansms.app.sms.Classification
import org.persiansms.app.sms.ClassificationConfidence
import org.persiansms.app.sms.ClassificationDecision
import org.persiansms.app.sms.ClassificationReason
import org.persiansms.app.sms.OfflineMessageClassifier
import org.persiansms.app.sms.ProtectionSignal

@Entity(tableName = "sms_classification", indices = [Index(value = ["version", "smsId"])])
internal data class SmsClassification(
    @PrimaryKey val smsId: Long,
    val classification: Classification,
    @ColumnInfo(defaultValue = "0") val version: Int,
    @ColumnInfo(defaultValue = "'LIMITED'") val confidence: ClassificationConfidence,
    @ColumnInfo(defaultValue = "''") val reasons: String,
    @ColumnInfo(defaultValue = "0") val protection: Int,
) {
    constructor(id: Long, decision: ClassificationDecision) : this(
        id,
        decision.classification,
        OfflineMessageClassifier.VERSION,
        decision.confidence,
        decision.reasons.joinToString(",") { it.name },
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
) {
    val canArchive: Boolean
        get() = !archived && category == Classification.PROMOTION && protection == 0 &&
            ((prediction == Classification.PROMOTION && confidence == ClassificationConfidence.HIGH) ||
                (spam == true && prediction in reviewableUnknowns))

    fun reasonCodes(): List<ClassificationReason> {
        val codes = reasons.split(',')
        return ClassificationReason.entries.filter { it.name in codes }
    }

    fun protectionSignals(): List<ProtectionSignal> =
        ProtectionSignal.entries.filter { (protection and it.mask) != 0 }

    private companion object {
        val reviewableUnknowns = setOf(Classification.UNKNOWN, Classification.PERSONAL)
    }
}

internal data class CategoryTotal(
    val category: Classification,
    val predictionCategory: Classification,
    val count: Int,
    val reviewed: Int,
    val falsePositives: Int,
    val falseNegatives: Int,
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

    @Query("SELECT smsId FROM sms_classification WHERE smsId > :after ORDER BY smsId LIMIT :limit")
    abstract suspend fun predictionIds(after: Long, limit: Int): List<Long>

    @Query("DELETE FROM sms_classification WHERE smsId IN (:ids)")
    abstract suspend fun removePredictions(ids: List<Long>)

    @Query("SELECT smsId FROM sms_classification WHERE version = :version AND smsId IN (:ids)")
    abstract suspend fun classifiedIds(ids: List<Long>, version: Int): List<Long>

    @Query(
        """SELECT r.smsId FROM sms_review r WHERE r.smsId IN (:ids) AND r.version = :version
            AND r.prediction = 'PROMOTION' AND r.category = 'PROMOTION'
            AND r.confidence = 'HIGH' AND r.protection = 0 AND r.archived = 0
            AND (r.spam IS NULL OR r.spam = 1)
            AND NOT EXISTS(SELECT 1 FROM sms_archive_override o WHERE o.smsId = r.smsId)""",
    )
    abstract suspend fun automaticArchiveCandidates(ids: List<Long>, version: Int): List<Long>

    @Upsert
    protected abstract suspend fun savePredictions(rows: List<SmsClassification>)

    @Query("DELETE FROM sms_classification WHERE smsId > :start AND smsId <= :end AND smsId NOT IN (:present)")
    protected abstract suspend fun prunePredictions(start: Long, end: Long, present: List<Long>)

    @Transaction
    open suspend fun saveBatch(scan: SmsScan, previousId: Long, present: List<Long>, predictions: List<SmsClassification>) {
        prunePredictions(previousId, scan.lastId, present.ifEmpty { listOf(0L) })
        if (predictions.isNotEmpty()) savePredictions(predictions)
        saveScan(scan)
    }

    @Query(
        """SELECT * FROM sms_review WHERE version = :version
            AND (:category IS NULL OR category = :category)
            AND (:confidence IS NULL OR confidence = :confidence)
            AND priority = :priority AND smsId <= :beforeId AND (smsId < :beforeId OR :inclusive)
            ORDER BY smsId DESC LIMIT :limit""",
    )
    abstract suspend fun reviewPage(
        version: Int,
        category: Classification?,
        confidence: ClassificationConfidence?,
        priority: Int,
        beforeId: Long,
        inclusive: Boolean,
        limit: Int,
    ): List<SmsReview>

    @Query(
        """SELECT * FROM sms_review WHERE version = :version
            AND (:category IS NULL OR category = :category)
            AND (:confidence IS NULL OR confidence = :confidence)
            AND priority = :priority AND smsId > :afterId
            ORDER BY smsId LIMIT :limit""",
    )
    abstract suspend fun newerReviewPage(
        version: Int,
        category: Classification?,
        confidence: ClassificationConfidence?,
        priority: Int,
        afterId: Long,
        limit: Int,
    ): List<SmsReview>

    @Query("SELECT * FROM sms_review WHERE smsId IN (:ids) AND version = :version")
    abstract suspend fun reviewRows(ids: List<Long>, version: Int): List<SmsReview>

    @Query(
        """SELECT category,
            CASE WHEN prediction = 'POSSIBLE_AUTHENTICATION' THEN 'AUTHENTICATION' ELSE prediction END AS predictionCategory,
            COUNT(*) AS count,
            COUNT(CASE WHEN reviewed THEN 1 END) AS reviewed,
            COUNT(CASE WHEN spam = 0 AND prediction = 'PROMOTION' THEN 1 END) AS falsePositives,
            COUNT(CASE WHEN spam = 1 AND prediction != 'PROMOTION' THEN 1 END) AS falseNegatives
            FROM sms_review WHERE version = :version GROUP BY category, predictionCategory""",
    )
    abstract suspend fun evaluation(version: Int): List<CategoryTotal>

    @Upsert
    abstract suspend fun saveFeedback(rows: List<SmsFeedback>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun rememberRestored(rows: List<SmsArchiveOverride>)

    @Query("DELETE FROM archive WHERE smsId IN (:ids)")
    abstract suspend fun unarchive(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun archiveAll(rows: List<ArchivedMessage>): List<Long>
}
