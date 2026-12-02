package org.persiansms.app.sms

import android.app.Activity
import android.app.Instrumentation
import android.os.Bundle
import androidx.room.Room
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.persiansms.app.data.sms.AdaptiveCandidate
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.IncomingReceipt
import org.persiansms.app.data.sms.SmsFeedback
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.sms.UnsubscribeAttempt
import org.persiansms.app.data.sms.UnsubscribeBatch
import org.persiansms.app.data.sms.UnsubscribeCandidate
import org.persiansms.app.data.sms.UnsubscribeSenderEvidence
import org.persiansms.app.data.sms.UnsubscribeScanInstruction
import org.persiansms.app.data.sms.UnsubscribeScanRow
import kotlinx.coroutines.flow.first
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.text.PersianSearch

class SmsRegressionInstrumentation : Instrumentation() {
    private var selectedTest: String? = null

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        selectedTest = arguments?.getString("case")
        start()
    }

    override fun onStart() = runBlocking {
        val tests = listOf(
            "reusedIdClearsRouting" to suspend { reusedIdClearsRouting() },
            "recoveryKeepsManualDecision" to suspend { recoveryKeepsManualDecision() },
            "routingCleanupRollsBackOnFailure" to suspend { routingCleanupRollsBackOnFailure() },
            "campaignRegressions" to suspend { campaignRegressions() },
            "recoveredIdClearsRouting" to suspend { recoveredIdClearsRouting() },
            "historyTailKeepsCheckpoint" to suspend { historyTailKeepsCheckpoint() },
            "essentialMessagesAndSearch" to suspend { essentialMessagesAndSearch() },
            "unsubscribeInstructions" to suspend { unsubscribeFixtures() },
            "unsubscribeRoom" to suspend { unsubscribeRoom() },
            "unsubscribeIncremental" to suspend { unsubscribeIncremental() },
        ).filter { selectedTest == null || it.first == selectedTest }
        val failures = tests.mapNotNull { (name, test) ->
            try {
                test()
                null
            } catch (error: Exception) {
                "$name (${error.message ?: error.javaClass.simpleName})"
            }
        }
        finish(if (failures.isEmpty()) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putInt("tests", tests.size)
            putInt("passed", tests.size - failures.size)
            putString("failures", failures.joinToString())
        })
    }

    private fun unsubscribeFixtures() {
        val sender = "10001234"
        val texts = listOf(
            "لغو11", "لغو ۱۱", "لَغْو‌ ١١", "لغو: ۱ ۱", "لغو １１",
            "برای لغو عدد ۱۱ را بفرستید", "عدد ۱۱ را برای لغو بفرستید",
            "unsubscribe: reply 11", "reply 11 to unsubscribe", "لإلغاء الاشتراك أرسل ١١",
        )
        for ((i, body) in texts.withIndex()) {
            check(unsubscribeInstructions(body, sender).any { it.command == "11" && it.eligibility == UnsubscribeEligibility.Bulk }) {
                "Positive fixture ${i + 1}"
            }
        }
        for ((i, body) in listOf("کد تایید ۱۱", "شماره لغو: ۱۱", "لغو ۱۱۰", "لغو ۱۱.۵", "لغو ۱۱ تومان", "لغو off", "لغو https://example.invalid", "به این پیامک پاسخ ندهید. لغو ۱۱").withIndex()) {
            check(unsubscribeInstructions(body, sender).none { it.eligibility != UnsubscribeEligibility.Review }) { "Negative fixture ${i + 1}" }
        }
        check(unsubscribeInstructions("برای لغو ۱۱ را به شماره ۳۰۰۰۱۲۳۴ ارسال کنید", sender).any { it.eligibility == UnsubscribeEligibility.Individual }) { "Explicit destination" }
        check(unsubscribeAddress("000000") == null)
        check(unsubscribeRecipient("+989120000000") == unsubscribeRecipient("09120000000"))
        check(confirmsUnsubscribe("اشتراک شما لغو شد"))
        check(!confirmsUnsubscribe("برای لغو عضویت ۱۱ ارسال کنید"))
    }

    private suspend fun unsubscribeIncremental() {
        val db = Room.inMemoryDatabaseBuilder(targetContext, SmsMetadataDatabase::class.java).build()
        try {
            val dao = db.bulkUnsubscribe()
            val number = "1000"
            val keys = setOf(number)
            val first = UnsubscribeCandidate(1, number, number, 1, number, number, number, 1, 10, 0, 4, "bulk")
            val second = first.copy(sourceId = 3, sourceDate = 30)
            dao.saveInstructions(listOf(first, second).map(::UnsubscribeScanInstruction))
            dao.saveScanRows(listOf(
                UnsubscribeScanRow(1, "old", 1, number, 10, false, true, true, false, true, "sender"),
                UnsubscribeScanRow(2, "sent", 1, number, 20, true, false, false, false, false, null),
                UnsubscribeScanRow(3, "new", 1, number, 30, false, true, true, false, true, "sender"),
            ))
            dao.rebuildCandidates(1, keys)
            dao.rebuildEvidence(1, keys)
            dao.rebuildProviderSends(1, keys)
            dao.refreshRecommendations(1, keys)
            check(dao.selectionCatalog().single().recommended)
            check(dao.candidates(1, keys).single().messageCount == 2L)
            dao.deleteScanRows(listOf(3))
            dao.deleteInstructions(listOf(3))
            dao.deleteEvidence(1, keys)
            dao.rebuildEvidence(1, keys)
            dao.deleteCandidates(1, keys)
            dao.rebuildCandidates(1, keys)
            check(dao.selectionCatalog().isEmpty())
            check(dao.candidates(1, keys).single().sourceId == 1L)
            dao.deleteScanRows(listOf(2))
            dao.deleteProviderSends(1, keys)
            dao.rebuildProviderSends(1, keys)
            check(dao.selectionCatalog().single().recipient == number)
            check(dao.scanTotals().rawSenders == 1)
        } finally {
            db.close()
        }
    }

    private suspend fun unsubscribeRoom() {
        val db = Room.inMemoryDatabaseBuilder(targetContext, SmsMetadataDatabase::class.java).build()
        try {
            val dao = db.bulkUnsubscribe()
            dao.saveSenderEvidence(listOf(
                UnsubscribeSenderEvidence(1, "1000", false, true),
                UnsubscribeSenderEvidence(2, "1000", true, false),
                UnsubscribeSenderEvidence(1, "2000", true, true),
            ))
            dao.saveCandidates(listOf(1 to "1000", 2 to "1000", 1 to "2000").map { (sim, key) ->
                UnsubscribeCandidate(sim, key, key, 1, key, key, key, 1, 1, 0, 4, "bulk")
            })
            dao.recommendPromotionalCandidates()
            check(dao.selectionCatalog().map { it.sourceSim to it.recommended } == listOf(1 to false, 2 to true))
            dao.saveProviderSend(2, "1000", 40)
            dao.saveProviderSend(2, "1000", 39)
            check(dao.unsubscribeBoundary(2, "1000") == 40L)
            check(dao.unsubscribeBoundary(1, "1000") == null)
            for (date in listOf(39L, 40L)) {
                dao.saveSenderEvidence(listOf(UnsubscribeSenderEvidence(2, "1000", true, false, date)))
                check(dao.selectionCatalog().none { it.sourceSim == 2 })
            }
            dao.saveSenderEvidence(listOf(UnsubscribeSenderEvidence(2, "1000", true, false, 41)))
            check(dao.selectionCatalog().any { it.sourceSim == 2 && it.recommended })
            dao.saveBatch(UnsubscribeBatch(token = "fixture", total = 2))
            dao.addAttempts((1..2).map { UnsubscribeAttempt("attempt-$it", "fixture", it, "1000", "1000", 1, it) })
            check(dao.begin("attempt-1", 10, 4) == 1)
            check(dao.begin("attempt-1", 11, 4) == 0)
            dao.recover()
            check(dao.progress().first()?.let { it.status == "stopped" && it.uncertain == 1 } == true)
            dao.recordUnsubscribeSent("attempt-1", Activity.RESULT_OK)
            dao.recordDelivery("attempt-1", true)
            check(dao.progress().first()?.let { it.sent == 1 && it.uncertain == 0 } == true)
            check(dao.cancel("fixture"))
            check(dao.next("fixture") == null)
        } finally {
            db.close()
        }
    }

    private suspend fun reusedIdClearsRouting() = withRepository { db, repository ->
        val id = 1L
        val dao = db.metadata()
        dao.restore(listOf(id))
        dao.archive(ArchivedMessage(id, 1, 1, ArchivedMessage.BUILT_IN))
        val previous = IncomingReceipt("previous", id)
        dao.completeIncoming(previous, null, null, ArchivedMessage.BUILT_IN)
        db.adaptiveSpam().saveCorrections(listOf(SmsFeedback(id, null, false, 1, Classification.PROMOTION, 1)))
        db.adaptiveSpam().index(listOf(AdaptiveCandidate(id, "old-fingerprint", pending = true)))

        val incoming = IncomingReceipt("current", id)
        check(!repository.completeIncoming(incoming, otpAnalysis(), "", insertedAt = 2))
        check(dao.notificationExcludedIds(listOf(id)).isEmpty())
        check(dao.canAutoArchive(id))
        check(db.adaptiveSpam().pending(10).isEmpty())
        check(db.classifications().predictions(listOf(id)).single().classification == Classification.AUTHENTICATION)
        check(dao.receivedSmsId(previous.key) == id)
        check(dao.receivedSmsId(incoming.key) == id)
    }

    private suspend fun recoveryKeepsManualDecision() = withRepository { db, repository ->
        val id = 2L
        val dao = db.metadata()
        dao.archive(ArchivedMessage(id, 1, 1, ArchivedMessage.MANUAL))
        db.adaptiveSpam().saveCorrections(listOf(SmsFeedback(id, null, true, 1, Classification.UNKNOWN, 1)))
        check(repository.completeIncoming(IncomingReceipt("recovery", id), otpAnalysis(), "", insertedAt = null))
        check(dao.archivedIds(listOf(id)) == listOf(id))
        check(!dao.canAutoArchive(id))
    }

    private suspend fun routingCleanupRollsBackOnFailure() = withRepository { db, _ ->
        val id = 3L
        val dao = db.metadata()
        dao.archive(ArchivedMessage(id, 1))
        class InterruptedWrite : Exception()
        try {
            db.withTransaction {
                dao.clearReusedMessageRouting(id)
                throw InterruptedWrite()
            }
        } catch (_: InterruptedWrite) {
            check(dao.archivedIds(listOf(id)) == listOf(id))
        }
    }

    private suspend fun recoveredIdClearsRouting() = withRepository { db, repository ->
        val id = 4L
        db.metadata().archive(ArchivedMessage(id, 1, 1, ArchivedMessage.BUILT_IN))
        check(!repository.completeIncoming(IncomingReceipt("replacement", id), otpAnalysis(), "", null, recoveredAt = 2))
        check(db.metadata().archivedIds(listOf(id)).isEmpty())
    }

    private fun campaignRegressions() {
        val affected = listOf(
            "حراج ویژه کیف؛ فقط ۱۹۹ هزار تومان",
            "ارز دیجیتال رایگان با اولین معامله! ثبت نام کنید و پاداش بگیرید: https://example.invalid",
            "فروشویژهکفشباتخفیف۴۰درصد؛سفارشدردهید https://example.invalid",
            "پیشنهاد ویژه بسته اینترنت ۱۰ گیگ فقط ۴۹ هزار تومان. همین حالا فعال کنید.",
            "عرض خاص: خصم ٤٠٪ على طلبك الأول. اشتر الآن: https://example.invalid",
            "بر اساس محصولاتی که قبلاً مشاهده کردید این گزینه را به شما پیشنهاد می‌کنیم. برای مشاهده و خرید کلیک کنید: https://example.invalid",
        )
        for ((index, message) in affected.withIndex()) {
            require(OfflineMessageClassifier.classify(message, "").archive) { "Fixture ${index + 1}" }
        }
        check(!OfflineMessageClassifier.classify("بسته اینترنت شما با موفقیت فعال شد و تا ۱۴۰۵/۰۹/۱۲ اعتبار دارد.", "").archive)
        check(!OfflineMessageClassifier.classify("سفارش شما ثبت شد. مبلغ: ۱۹۹ هزار تومان.", "").archive)
        check(!OfflineMessageClassifier.classify("خصم ٤٠٪", "").archive)
    }

    private fun historyTailKeepsCheckpoint() {
        check(historyPageEnd(128, 2519) == 128L)
        check(historyPageEnd(null, 2519) == 2519L)
        check(runCatching { verifyHistoryTail(hasMore = true) }.isFailure)
        verifyHistoryTail(hasMore = false)
    }

    private fun essentialMessagesAndSearch() {
        val otp = otpAnalysis().decision
        check(otp.classification == Classification.AUTHENTICATION && !otp.archive)
        val receipt = OfflineMessageClassifier.classify(
            "واریز: ۵۰۰٬۰۰۰ ریال\nمانده: ۸٬۰۰۰٬۰۰۰ ریال\nخرید ویژه با ۳۰ درصد تخفیف: https://example.invalid",
            "",
        )
        check(receipt.classification == Classification.FINANCIAL && !receipt.archive)
        check(PersianSearch("ميروم 42").matches("می‌روم ۴۲"))
    }

    private fun otpAnalysis() = OfflineMessageClassifier.analyze(
        "کد ورود آزمایشی شما: ۴۸۲۶۹۱. این کد را با کسی به اشتراک نگذارید.",
        "",
    )

    private suspend fun withRepository(
        test: suspend (SmsMetadataDatabase, AdaptiveSpamRepository) -> Unit,
    ) {
        val context = targetContext
        val database = Room.inMemoryDatabaseBuilder(context, SmsMetadataDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repository = AdaptiveSpamRepository(
                database, SmsAccessManager(context), SmsProvider(context), SmsContacts(context), Mutex(), scope,
            )
            test(database, repository)
        } finally {
            scope.cancel()
            database.close()
        }
    }
}
