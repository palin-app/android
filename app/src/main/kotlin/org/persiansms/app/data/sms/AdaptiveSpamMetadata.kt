package org.persiansms.app.data.sms

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "adaptive_preferences")
internal data class AdaptivePreferences(
    @PrimaryKey val id: Int = 1,
    val salt: String,
    val version: Int,
    val learning: Boolean = true,
    val history: Boolean = true,
    val indexedThrough: Long = 0,
)

@Entity(tableName = "adaptive_rules", indices = [Index(value = ["contextKey"]), Index(value = ["intentKey"])])
internal data class AdaptiveRule(
    @PrimaryKey val fingerprint: String,
    val version: Int,
    val reason: String,
    val enabled: Boolean = true,
    val contextKey: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val contextIndexed: Boolean = false,
    val intentKey: String? = null,
    @androidx.room.ColumnInfo(defaultValue = "0") val intentIndexed: Boolean = false,
)

@Entity(tableName = "adaptive_feedback", indices = [Index(value = ["fingerprint", "smsId", "id"])])
internal data class AdaptiveFeedback(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fingerprint: String,
    val smsId: Long,
    val sample: String,
    val spam: Boolean,
)

@Entity(tableName = "adaptive_candidates", indices = [
    Index(value = ["fingerprint"]), Index(value = ["pending", "smsId"]),
    Index(value = ["contextKey"]), Index(value = ["intentKey"]), Index(value = ["exactKey"]),
])
internal data class AdaptiveCandidate(
    @PrimaryKey val smsId: Long,
    val fingerprint: String,
    val pending: Boolean = true,
    val contextKey: String? = null,
    val intentKey: String? = null,
    val exactKey: String? = null,
)

internal data class AdaptiveCandidateKeys(
    val smsId: Long,
    val fingerprint: String,
    val contextKey: String?,
    val intentKey: String?,
    val exactKey: String?,
)

internal data class AdaptiveRuleSummary(
    val fingerprint: String,
    val reason: String,
    val enabled: Boolean,
    val positive: Int,
    val negative: Int,
    val contextKey: String?,
    val intentKey: String?,
) {
    val filters: Boolean get() = enabled && positive > 0 && negative == 0
    val protects: Boolean get() = enabled && negative > 0
}

internal data class AdaptiveSpamState(
    val learning: Boolean = true,
    val history: Boolean = true,
    val corrections: Int = 0,
    val filtered: Int = 0,
    val rules: List<AdaptiveRuleSummary> = emptyList(),
    val canUndo: Boolean = false,
    val palin: org.persiansms.app.sms.PalinLearningOverview? = null,
)

@Dao
internal abstract class AdaptiveSpamDao {
    @Query("SELECT * FROM adaptive_preferences WHERE id = 1")
    abstract suspend fun preferences(): AdaptivePreferences?

    @Query("SELECT * FROM adaptive_preferences WHERE id = 1")
    abstract fun observePreferences(): Flow<AdaptivePreferences?>

    @Upsert
    abstract suspend fun savePreferences(preferences: AdaptivePreferences)

    @Query("UPDATE adaptive_preferences SET indexedThrough = :through WHERE id = 1")
    abstract suspend fun advanceIndex(through: Long)

    @Query(RULE_SUMMARIES + " WHERE r.version = :version GROUP BY r.fingerprint ORDER BY r.fingerprint")
    abstract fun observeRules(version: Int): Flow<List<AdaptiveRuleSummary>>

    @Query(RULE_SUMMARIES + " WHERE r.version = :version AND r.fingerprint = :fingerprint GROUP BY r.fingerprint")
    abstract suspend fun rule(fingerprint: String, version: Int): AdaptiveRuleSummary?

    @Query(
        RULE_SUMMARIES + """ WHERE r.version = :version
            AND (r.fingerprint = :fingerprint OR r.fingerprint = :exactKey OR r.contextKey = :contextKey OR r.intentKey = :intentKey)
            GROUP BY r.fingerprint""",
    )
    abstract suspend fun matchingRules(
        fingerprint: String,
        contextKey: String?,
        intentKey: String?,
        exactKey: String?,
        version: Int,
    ): List<AdaptiveRuleSummary>

    @Query(
        RULE_SUMMARIES + """ WHERE r.version = :version
            AND (r.fingerprint IN (:fingerprints) OR r.contextKey IN (:contexts) OR r.intentKey IN (:intents))
            GROUP BY r.fingerprint""",
    )
    abstract suspend fun matchingBatchRules(
        version: Int,
        fingerprints: List<String>,
        contexts: List<String>,
        intents: List<String>,
    ): List<AdaptiveRuleSummary>

    @Query(
        """SELECT salt FROM adaptive_preferences WHERE id = 1 AND version = :version
            AND EXISTS (SELECT 1 FROM adaptive_rules)""",
    )
    abstract suspend fun historyScanSalt(version: Int): String?

    @Query("SELECT COUNT(*) FROM adaptive_rules")
    abstract suspend fun ruleCount(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM adaptive_rules WHERE fingerprint GLOB 'exact:*')")
    abstract suspend fun hasExactRules(): Boolean

    @Query("UPDATE adaptive_preferences SET indexedThrough = 0 WHERE id = 1")
    abstract suspend fun rewindCandidateIndex()

    @Query("SELECT fingerprint FROM adaptive_rules WHERE version = :version")
    abstract suspend fun ruleKeys(version: Int): List<String>

    @Query("SELECT DISTINCT contextKey FROM adaptive_rules WHERE version = :version AND contextKey IS NOT NULL")
    abstract suspend fun contextKeys(version: Int): List<String>

    @Query("SELECT DISTINCT intentKey FROM adaptive_rules WHERE version = :version AND intentKey IS NOT NULL")
    abstract suspend fun intentKeys(version: Int): List<String>

    @Query(
        """SELECT fingerprint FROM adaptive_rules WHERE version = :version
            AND (contextIndexed = 0 OR intentIndexed = 0) ORDER BY fingerprint LIMIT :limit""",
    )
    abstract suspend fun rulesWithoutKeys(version: Int, limit: Int): List<String>

    @Query("SELECT DISTINCT smsId FROM adaptive_feedback WHERE fingerprint = :fingerprint ORDER BY smsId DESC LIMIT :limit")
    abstract suspend fun exampleIds(fingerprint: String, limit: Int): List<Long>

    @Query(
        """UPDATE adaptive_rules SET contextKey = COALESCE(contextKey, :contextKey), contextIndexed = 1
            WHERE fingerprint = :fingerprint""",
    )
    abstract suspend fun saveRuleContext(fingerprint: String, contextKey: String?)

    @Query(
        """UPDATE adaptive_rules SET intentKey = COALESCE(intentKey, :intentKey), intentIndexed = 1
            WHERE fingerprint = :fingerprint""",
    )
    abstract suspend fun saveRuleIntent(fingerprint: String, intentKey: String?)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun addRule(rule: AdaptiveRule)

    @Query("UPDATE adaptive_rules SET enabled = :enabled WHERE fingerprint = :fingerprint")
    abstract suspend fun enableRule(fingerprint: String, enabled: Boolean)

    @Query("DELETE FROM adaptive_rules WHERE fingerprint = :fingerprint")
    abstract suspend fun removeRule(fingerprint: String)

    @Query("DELETE FROM adaptive_rules")
    abstract suspend fun clearRules()

    @Query("SELECT COUNT(*) FROM adaptive_feedback")
    abstract suspend fun feedbackCount(): Int

    @Query("SELECT EXISTS(SELECT 1 FROM adaptive_feedback)")
    abstract fun observeUndo(): Flow<Boolean>

    @Query("SELECT COUNT(*) FROM sms_feedback WHERE spam IS NOT NULL")
    abstract fun observeCorrections(): Flow<Int>

    @Query("SELECT COUNT(*) FROM archive WHERE origin = 'learned'")
    abstract fun observeFiltered(): Flow<Int>

    @Query("SELECT * FROM adaptive_feedback ORDER BY id DESC LIMIT 1")
    abstract suspend fun latestFeedback(): AdaptiveFeedback?

    @Query("SELECT * FROM adaptive_feedback WHERE spam = 1 ORDER BY id LIMIT 1")
    abstract suspend fun oldestPositive(): AdaptiveFeedback?

    @Query("SELECT EXISTS(SELECT 1 FROM adaptive_feedback WHERE fingerprint = :fingerprint)")
    abstract suspend fun hasRuleFeedback(fingerprint: String): Boolean

    @Query("SELECT * FROM adaptive_feedback WHERE fingerprint = :fingerprint AND smsId = :smsId ORDER BY id DESC LIMIT 1")
    abstract suspend fun lastVote(fingerprint: String, smsId: Long): AdaptiveFeedback?

    @Insert
    abstract suspend fun addFeedback(feedback: AdaptiveFeedback)

    @Query("DELETE FROM adaptive_feedback WHERE id = :id")
    abstract suspend fun removeFeedback(id: Long)

    @Query("DELETE FROM adaptive_feedback WHERE fingerprint = :fingerprint")
    abstract suspend fun removeRuleFeedback(fingerprint: String)

    @Query("DELETE FROM adaptive_feedback")
    abstract suspend fun clearFeedback()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    abstract suspend fun index(candidates: List<AdaptiveCandidate>)

    @androidx.room.Update(entity = AdaptiveCandidate::class)
    abstract suspend fun updateCandidateKeys(candidates: List<AdaptiveCandidateKeys>)

    @Query(
        """UPDATE adaptive_candidates SET pending = 1 WHERE fingerprint = :fingerprint OR exactKey = :fingerprint
            OR contextKey = (SELECT contextKey FROM adaptive_rules WHERE fingerprint = :fingerprint)
            OR intentKey = (SELECT intentKey FROM adaptive_rules WHERE fingerprint = :fingerprint)""",
    )
    abstract suspend fun recheck(fingerprint: String)

    @Query(
        """UPDATE adaptive_candidates SET pending = 1 WHERE fingerprint IN (SELECT fingerprint FROM adaptive_rules)
            OR exactKey IN (SELECT fingerprint FROM adaptive_rules)
            OR contextKey IN (SELECT contextKey FROM adaptive_rules WHERE contextKey IS NOT NULL)
            OR intentKey IN (SELECT intentKey FROM adaptive_rules WHERE intentKey IS NOT NULL)""",
    )
    abstract suspend fun recheckRules()

    @Query("UPDATE adaptive_candidates SET pending = 1 WHERE smsId IN (:ids)")
    abstract suspend fun recheckCandidates(ids: List<Long>)

    @Query("UPDATE adaptive_candidates SET pending = 1")
    abstract suspend fun recheckIndex()

    @Query("SELECT * FROM adaptive_candidates WHERE pending = 1 ORDER BY smsId LIMIT :limit")
    abstract suspend fun pending(limit: Int): List<AdaptiveCandidate>

    @Query("SELECT * FROM adaptive_candidates WHERE smsId IN (:ids)")
    abstract suspend fun candidates(ids: List<Long>): List<AdaptiveCandidate>

    @Query("UPDATE adaptive_candidates SET pending = 0 WHERE pending = 1 AND smsId IN (:ids)")
    abstract suspend fun complete(ids: List<Long>)

    @Query("DELETE FROM adaptive_candidates WHERE smsId IN (:ids)")
    abstract suspend fun removeCandidates(ids: List<Long>)

    @Query("SELECT smsId, archivedAt, smsDate, origin FROM archive WHERE smsId IN (:ids)")
    abstract suspend fun archives(ids: List<Long>): List<ArchivedMessage>

    @Query("UPDATE archive SET origin = :origin WHERE smsId IN (:ids)")
    abstract suspend fun updateOrigins(ids: List<Long>, origin: String)

    @Query("SELECT smsId FROM sms_feedback WHERE spam IS NOT NULL AND smsId IN (:ids)")
    abstract suspend fun manuallyReviewed(ids: List<Long>): List<Long>

    @Upsert
    abstract suspend fun saveCorrections(corrections: List<SmsFeedback>)

    companion object {
        private const val RULE_SUMMARIES =
            """SELECT r.fingerprint, r.reason, r.enabled, r.contextKey, r.intentKey,
                COUNT(DISTINCT CASE WHEN f.spam = 1 THEN f.sample END) AS positive,
                COUNT(DISTINCT CASE WHEN f.spam = 0 THEN f.sample END) AS negative
                FROM adaptive_rules r LEFT JOIN adaptive_feedback f
                ON f.fingerprint = r.fingerprint AND f.id = (
                    SELECT MAX(v.id) FROM adaptive_feedback v WHERE v.fingerprint = f.fingerprint AND v.smsId = f.smsId
                )"""
    }
}
