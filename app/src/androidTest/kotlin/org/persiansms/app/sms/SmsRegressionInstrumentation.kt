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
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.text.PersianSearch

class SmsRegressionInstrumentation : Instrumentation() {
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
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
        )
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
