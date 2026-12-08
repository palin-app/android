package org.persiansms.app.sms

import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.IncomingReceipt
import org.persiansms.app.data.sms.PalinDecisionRecord
import org.persiansms.app.data.sms.SmsClassification
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.sms.classification.HistoryDecision
import org.persiansms.app.sms.classification.PalinAssessment
import org.persiansms.app.sms.classification.PalinModel
import org.persiansms.app.sms.classification.PalinRoutingClassifier

internal class PalinRoutingStore(
    private val database: SmsMetadataDatabase,
    private val learning: PalinLearningRepository,
    private val contacts: SmsContacts,
    private val legacyProtection: suspend (List<AdaptiveSpamRepository.HistoryResult>) -> Set<Long>,
) {
    private val metadata = database.metadata()
    private val archives = database.adaptiveSpam()

    data class HistoryChanges(val added: Int = 0, val restored: Int = 0)

    suspend fun complete(
        receipt: IncomingReceipt, result: HistoryDecision?, sender: String, body: String, date: Long?, inserted: Boolean,
    ): Boolean {
        val revision = contacts.revision.value
        val saved = contacts.savedNumbers()
        val row = date?.let { ScanSms(receipt.smsId, sender, body, it) }
        val key = spamSenderKey(sender)
        val records = if (row != null && result != null) {
            listOf(AdaptiveSpamRepository.HistoryResult(row, result.decision, result.pattern, result.palin))
        } else emptyList()
        val legacy = receipt.smsId in legacyProtection(records)
        val fingerprint = row?.let { identity(it) }
        val (archived, queued) = database.withTransaction {
            val id = receipt.smsId
            if (inserted || date != null && metadata.datedRouting(listOf(id)).any { it.smsDate != date }) {
                metadata.clearReusedMessageRouting(id)
            }
            val blockedSender = key?.takeIf { metadata.hasSpamSender(it) }
            if (blockedSender != null && date != null) learning.senderLearning.queueSample(blockedSender, id, date)
            val plan = plan(
                result?.palin,
                blockedSender != null,
                !metadata.canAutoArchive(id),
                saved?.takeIf { contacts.revision.value == revision }?.containsContact(sender),
                legacy,
            )
            learning.index(records)
            val final = metadata.completeIncoming(
                receipt,
                result?.decision?.let { SmsClassification(id, it, PalinRoutingClassifier.ROUTING_REVISION) },
                date.takeIf { plan.archive && plan.origin != Origin.RULE },
                if (plan.origin == Origin.ADAPTIVE) ArchivedMessage.LEARNED else ArchivedMessage.BUILT_IN,
            )
            if (plan.origin == Origin.RULE && date != null) {
                metadata.archive(ArchivedMessage(id, date, date, ArchivedMessage.SENDER_RULE))
            }
            if (row != null && fingerprint != null && result?.palin != null && plan.origin != Origin.MANUAL) {
                val currentlyArchived = plan.archive || metadata.archivedIds(listOf(id)).isNotEmpty()
                learning.dao.saveDecisions(listOf(record(row, result.palin, fingerprint, plan, currentlyArchived)))
            }
            (final || plan.origin == Origin.RULE) to (blockedSender != null && date != null)
        }
        if (queued) learning.schedule()
        return archived
    }

    suspend fun applyHistory(
        ids: List<Long>, results: List<AdaptiveSpamRepository.HistoryResult>, saved: Set<String>?,
        allowBaseArchive: Boolean,
    ): HistoryChanges {
        if (results.isEmpty()) return HistoryChanges()
        val previous = archives.archives(ids).associateBy(ArchivedMessage::smsId)
        val previousDecisions = if (allowBaseArchive) emptyMap() else
            learning.dao.decisions(ids).associateBy(PalinDecisionRecord::smsId)
        val manual = metadata.autoArchiveExcludedIds(ids).toHashSet()
        val protected = legacyProtection(results)
        val senderRules = results.mapNotNull { spamSenderKey(it.row.address) }.distinct().let { keys ->
            if (keys.isEmpty()) emptySet() else metadata.spamSenderMatches(keys).toHashSet()
        }
        val fingerprints = withContext(Dispatchers.Default) { results.associate { it.row.id to identity(it.row) } }
        val now = System.currentTimeMillis()
        val added = ArrayList<ArchivedMessage>()
        val restored = ArrayList<Long>()
        val records = ArrayList<PalinDecisionRecord>()
        for ((row, _, _, assessment) in results) {
            val id = row.id
            val isSaved = saved?.containsContact(row.address)
            val plan = plan(assessment, spamSenderKey(row.address) in senderRules, id in manual, isSaved, id in protected)
            val old = previous[id]
            if (old?.smsDate != null && old.smsDate != row.date) continue
            val automatic = old?.origin == ArchivedMessage.BUILT_IN || old?.origin == ArchivedMessage.LEARNED
            val restore = automatic && old.smsDate == row.date && !plan.archive && when (plan.origin) {
                Origin.PROTECTION -> old.origin == ArchivedMessage.LEARNED || assessment?.base?.supportsRestoration == true
                Origin.ADAPTIVE -> assessment?.match?.spam == false
                Origin.LEGACY_FEEDBACK -> true
                Origin.CONTACT -> true
                Origin.BASE -> old.origin == ArchivedMessage.LEARNED && assessment?.baseProbability != null
                else -> false
            }
            val fingerprint = fingerprints.getValue(id)
            val previousAdaptiveKeep = previousDecisions[id]?.let {
                it.smsDate == row.date && it.fingerprint == fingerprint && it.influenced && !it.finalSpam
            } == true
            val archive = plan.archive && (allowBaseArchive || plan.origin != Origin.BASE || previousAdaptiveKeep)
            if (archive && old == null) {
                val origin = when (plan.origin) {
                    Origin.RULE -> ArchivedMessage.SENDER_RULE
                    Origin.ADAPTIVE -> ArchivedMessage.LEARNED
                    else -> ArchivedMessage.BUILT_IN
                }
                added += ArchivedMessage(id, now, row.date, origin)
            }
            if (restore) restored += id
            if (assessment != null && plan.origin != Origin.MANUAL && (old == null || automatic || plan.origin == Origin.RULE)) {
                if (allowBaseArchive || archive || assessment.base.archive != assessment.decision.archive || restore || automatic) {
                    val applied = if (old != null && !restore && !plan.archive) Origin.RETAINED else plan.origin
                    records += record(row, assessment, fingerprint, plan.copy(origin = applied),
                        archive || old != null && !restore)
                }
            }
        }
        if (restored.isNotEmpty()) metadata.unarchive(restored)
        if (added.isNotEmpty()) metadata.archiveAll(added)
        if (records.isNotEmpty()) learning.dao.saveDecisions(records)
        return HistoryChanges(added.size, restored.size)
    }

    private suspend fun identity(row: ScanSms): String =
        learning.ready().personalization.fingerprints.message(row.id, row.date, row.address, row.body)

    private enum class Origin { BASE, ADAPTIVE, PROTECTION, LEGACY_FEEDBACK, CONTACT, CONTACT_ACCESS, MANUAL, RULE, RETAINED, UNAVAILABLE }

    private data class Plan(val archive: Boolean, val origin: Origin)

    private fun plan(assessment: PalinAssessment?, senderRule: Boolean, manual: Boolean, saved: Boolean?, legacy: Boolean): Plan {
        if (manual) return Plan(false, Origin.MANUAL)
        if (senderRule) return Plan(true, Origin.RULE)
        val match = assessment?.match
        if (match?.exact == true) return Plan(match.spam, Origin.ADAPTIVE)
        if (assessment == null) return Plan(false, Origin.UNAVAILABLE)
        val (base, decision) = assessment
        if (base.protection.isNotEmpty() || base.supportsRestoration) return Plan(false, Origin.PROTECTION)
        if (legacy && base.archive) return Plan(false, Origin.LEGACY_FEEDBACK)
        if (saved == true && (base.archive || decision.archive) && !base.archiveFromSavedContact) return Plan(false, Origin.CONTACT)
        if (saved == null && (base.archive || decision.archive)) return Plan(false, Origin.CONTACT_ACCESS)
        return Plan(decision.archive, if (base.archive != decision.archive) Origin.ADAPTIVE else Origin.BASE)
    }

    private fun record(row: ScanSms, assessment: PalinAssessment, fingerprint: String, plan: Plan, archive: Boolean) =
        PalinDecisionRecord(
            row.id, row.date, fingerprint, assessment.base.classification.name, assessment.base.archive, archive,
            assessment.baseProbability ?: 0.0, 0.0,
            assessment.decision.reasons.joinToString(",") { it.name },
            assessment.guard.name,
            plan.origin.name.lowercase(java.util.Locale.ROOT),
            plan.origin == Origin.ADAPTIVE && assessment.base.archive != archive,
            PalinModel.RELEASE_VERSION, PalinModel.SOURCE_SHA256, PalinRoutingClassifier.ROUTING_REVISION,
        )
}
