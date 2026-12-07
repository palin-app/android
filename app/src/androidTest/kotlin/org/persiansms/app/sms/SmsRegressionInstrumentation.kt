package org.persiansms.app.sms

import android.Manifest
import android.app.Activity
import android.app.Instrumentation
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.os.Debug
import android.util.Log
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.InboxOrder
import org.persiansms.app.data.InboxReadFilter
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.data.ThreadDraft
import org.persiansms.app.data.sms.AdaptiveCandidate
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.IncomingReceipt
import org.persiansms.app.data.sms.OutgoingRequest
import org.persiansms.app.data.sms.SmsClassification
import org.persiansms.app.data.sms.SmsFeedback
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.data.sms.UnsubscribeAttempt
import org.persiansms.app.data.sms.UnsubscribeBatch
import org.persiansms.app.data.sms.UnsubscribeCandidate
import org.persiansms.app.data.sms.UnsubscribeSenderEvidence
import org.persiansms.app.data.sms.UnsubscribeScanInstruction
import org.persiansms.app.data.sms.UnsubscribeScanRow
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.PalayRoutingClassifier
import org.persiansms.app.sms.classification.PalayModel
import org.persiansms.app.sms.classification.PalayProtection
import java.io.File
import java.util.concurrent.atomic.AtomicLong

class SmsRegressionInstrumentation : Instrumentation() {
    private var selectedTest: String? = null
    private var syntheticTelephony = false

    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        selectedTest = arguments?.getString("case")
        syntheticTelephony = arguments?.getString("syntheticTelephony") == "true"
        start()
    }

    override fun onStart() = runBlocking {
        if (selectedTest == "palayProductionHistory") {
            runProductionHistory()
            return@runBlocking
        }
        val tests = buildList {
            addAll(listOf(
                "reusedIdClearsRouting" to suspend { reusedIdClearsRouting() },
                "recoveryKeepsManualDecision" to suspend { recoveryKeepsManualDecision() },
                "routingCleanupRollsBackOnFailure" to suspend { routingCleanupRollsBackOnFailure() },
                "recoveredIdClearsRouting" to suspend { recoveredIdClearsRouting() },
                "unsubscribeRoom" to suspend { unsubscribeRoom() },
                "unsubscribeIncremental" to suspend { unsubscribeIncremental() },
                "multipartStatus" to suspend { multipartStatus() },
                "migrationPreservesArchive" to suspend { migrationPreservesArchive() },
                "settingsAndDrafts" to suspend { settingsAndDrafts() },
                "adaptiveFeedback" to suspend { adaptiveFeedback() },
                "classifierV29HistoryRouting" to suspend { classifierV29HistoryRouting() },
                "classifierV30HistoryRouting" to suspend { classifierV30HistoryRouting() },
                "platformDeclarations" to suspend { platformDeclarations() },
                "composeAndClipboardLimits" to suspend { composeAndClipboardLimits() },
                "encryptedBackup" to suspend { encryptedBackup() },
                "palayRuntime" to suspend { verifyPalayRuntime() },
            ))
            if (syntheticTelephony) {
                add("syntheticTelephony" to suspend { SmsPlatformRegression(targetContext).run() })
                add("largeHistory" to suspend { SmsPlatformRegression(targetContext).largeHistory() })
            }
        }.filter { selectedTest == null || it.first == selectedTest }
        val failures = tests.mapNotNull { (name, test) ->
            try {
                withTimeout(if (name == "largeHistory") 90_000 else 25_000) { test() }
                null
            } catch (error: Exception) {
                val location = error.stackTrace.firstOrNull {
                    it.fileName in setOf("SmsRegressionInstrumentation.kt", "SmsPlatformRegression.kt")
                }
                "$name (${error.message ?: error.javaClass.simpleName}) at ${location?.fileName}:${location?.lineNumber}"
            }
        }
        finish(if (tests.isNotEmpty() && failures.isEmpty()) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putInt("tests", tests.size)
            putInt("passed", tests.size - failures.size)
            putString("failures", if (tests.isEmpty()) "No matching test" else failures.joinToString())
        })
    }

    private suspend fun runProductionHistory() = kotlinx.coroutines.coroutineScope {
        val result = Bundle()
        val services = SmsServices.get(targetContext)
        val peakPss = AtomicLong(Debug.getPss())
        val memory = launch(Dispatchers.IO) {
            while (true) {
                val sample = Debug.getPss()
                peakPss.updateAndGet { maxOf(it, sample) }
                delay(4_000)
            }
        }
        val success = try {
            withTimeout(18 * 60_000L) {
                verifyPalayRuntime()
                val classification = services.classification
                val progress = launch(Dispatchers.IO) {
                    var last = 0
                    classification.observeScan().collect { scan ->
                        if (scan != null && scan.processed - last >= 2_000) {
                            last = scan.processed
                            Log.i("PersianSMS.PalayScan", "Processed ${scan.processed} incoming messages")
                        }
                    }
                }
                try {
                    classification.start()
                    val started = classification.observeScan().first {
                        it != null && (it.processed > 0 || it.status == ScanStatus.FAILED)
                    }
                    check(started?.status == ScanStatus.RUNNING)
                    classification.stop(ScanStatus.PAUSED)
                    val paused = checkNotNull(classification.observeScan().first { it?.status == ScanStatus.PAUSED })
                    check(paused.lastId > 0)
                    classification.start()
                    val finished = checkNotNull(classification.observeScan().first {
                        it?.status in setOf(ScanStatus.COMPLETE, ScanStatus.FAILED, ScanStatus.PAUSED) &&
                            (it?.lastId != paused.lastId || it?.status == ScanStatus.FAILED)
                    })
                    check(finished.status == ScanStatus.COMPLETE)
                    check(finished.version == PalayRoutingClassifier.ROUTING_REVISION)
                    result.putInt("processed", finished.processed)
                    result.putInt("addedToSpam", finished.addedToSpam ?: 0)
                    result.putLong("elapsedMillis", finished.elapsedMillis)
                    result.putLong("pausedAt", paused.lastId)
                    result.putLong("endPssKiB", Debug.getPss())
                    result.putLong("peakPssKiB", maxOf(peakPss.get(), Debug.getPss()))
                } finally {
                    progress.cancelAndJoin()
                }
            }
            true
        } catch (error: Exception) {
            result.putString("failure", error.javaClass.simpleName)
            result.putString("location", error.stackTrace.firstOrNull { it.fileName == "SmsRegressionInstrumentation.kt" }?.toString())
            false
        } finally {
            memory.cancelAndJoin()
        }
        finish(if (success) Activity.RESULT_OK else Activity.RESULT_CANCELED, result)
    }

    private suspend fun verifyPalayRuntime() {
        val services = SmsServices.get(targetContext)
        val classifier = services.routingClassifier
        val offer = "ثبت سفارش با هدیه شروع شد. هنوز اشتراکی با این پیشنهاد تمدید نشده. اگر میخواهی، خرید را ثبت کن."
        val auth = "کد ورود شما: ۱۲۳۴۵۶. کد را در اختیار دیگران قرار ندهید."
        val candidate = withContext(Dispatchers.Default) { classifier.inspect(offer, "") }
        check(classifier.version == PalayRoutingClassifier.ROUTING_REVISION)
        check(candidate.probability != null && candidate.probability in 0.0..1.0)
        check(candidate.guardAction == PalayProtection.Action.CAMPAIGN_NEGATED_ACCOUNT)
        val promo = "جشنواره فروش ویژه فقط تا امشب، تخفیف خرید و ارسال رایگان. همین حالا سفارش دهید"
        val expected = withContext(Dispatchers.Default) { classifier.inspect(promo, "") }
        check(checkNotNull(expected.probability) >= PalayModel.THRESHOLD && expected.analysis.decision.archive)
        check(services.transport.analyzeIncoming(promo, "")?.decision == expected.analysis.decision)
        val protected = checkNotNull(services.transport.analyzeIncoming(auth, "")).decision
        check(!protected.archive && protected.protection.isNotEmpty())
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

    private suspend fun classifierV29HistoryRouting() = withRepository { db, _ ->
        val metadata = db.metadata()
        val classifications = db.classifications()
        val version = OfflineMessageClassifier.VERSION
        val offer = OfflineMessageClassifier.classify("بسته ۱٫۵ گیگابایتی با تخفیف ۳۰ درصد، همین حالا فعال کنید", "")
        val notice = OfflineMessageClassifier.classify("سیم‌کارت اعتباری شما به دائمی تبدیل شد", "")
        check(offer.archive)
        val ids = (1L..6L).toList()
        metadata.archiveAll(listOf(
            ArchivedMessage(3, 10, 10, ArchivedMessage.BUILT_IN),
            ArchivedMessage(4, 10, 10, ArchivedMessage.BUILT_IN),
            ArchivedMessage(5, 10, 10, ArchivedMessage.MANUAL),
        ))
        db.adaptiveSpam().saveCorrections(listOf(
            SmsFeedback(1, null, false, 10, Classification.PROMOTION, version - 1),
            SmsFeedback(4, null, true, 10, Classification.PROMOTION, version - 1),
        ))
        metadata.restore(listOf(6))
        val scan = SmsScan(version = version, upperId = 6, lastId = 6)
        classifications.saveBatch(scan, 0, ids, ids.map { SmsClassification(it, if (it in 3L..5L) notice else offer) })
        check(classifications.automaticArchiveCandidates(ids, version) == listOf(2L))
        check(classifications.protectedAutomaticArchives(ids, version) == listOf(3L))
        check(classifications.builtInArchivesForReclassification(ids) == listOf(3L))
    }

    private suspend fun classifierV30HistoryRouting() = withRepository { db, _ ->
        val metadata = db.metadata()
        val classifications = db.classifications()
        val version = OfflineMessageClassifier.VERSION
        val completed = OfflineMessageClassifier.classify(
            "پرداخت بانکی برای فعالسازی بسته اینترنت با موفقیت انجام شد. شماره پیگیری بانکی: ۴۸۱۷۵۹",
            "",
        )
        val possibleOtp = OfflineMessageClassifier.classify("کد تایید شما در پیام بعدی ارسال خواهد شد.", "")
        val offer = OfflineMessageClassifier.classify("بسته تخفیف‌دار مکالمه. کد فعال‌سازی *۱۲۰*۷#", "")
        check(completed.protection.isNotEmpty() && possibleOtp.classification == Classification.POSSIBLE_AUTHENTICATION && offer.archive)
        val ids = (1L..8L).toList()
        metadata.archiveAll(listOf(
            ArchivedMessage(1, 10, 10, ArchivedMessage.BUILT_IN),
            ArchivedMessage(2, 10, 10, ArchivedMessage.LEARNED),
            ArchivedMessage(3, 10, 10, ArchivedMessage.MANUAL),
            ArchivedMessage(4, 10, 10, ArchivedMessage.SENDER_RULE),
            ArchivedMessage(5, 10, 10, ArchivedMessage.LEARNED),
            ArchivedMessage(6, 10, origin = ArchivedMessage.BUILT_IN),
            ArchivedMessage(8, 10, 10, ArchivedMessage.LEGACY),
        ))
        db.adaptiveSpam().saveCorrections(listOf(
            SmsFeedback(5, null, true, 10, Classification.PROMOTION, version - 1),
            SmsFeedback(7, null, false, 10, Classification.PROMOTION, version - 1),
        ))
        val scan = SmsScan(version = version, upperId = 8, lastId = 8)
        classifications.saveBatch(scan, 0, ids, ids.map {
            SmsClassification(it, when (it) {
                2L -> possibleOtp
                7L -> offer
                else -> completed
            })
        })
        check(classifications.protectedAutomaticArchives(ids, version).toSet() == setOf(1L, 2L))
        check(classifications.automaticArchiveCandidates(ids, version).isEmpty())
        metadata.unarchive(classifications.protectedAutomaticArchives(ids, version))
        check(metadata.archivedIds(ids).toSet() == setOf(3L, 4L, 5L, 6L, 8L))
    }

    private suspend fun recoveredIdClearsRouting() = withRepository { db, repository ->
        val id = 4L
        db.metadata().archive(ArchivedMessage(id, 1, 1, ArchivedMessage.BUILT_IN))
        check(!repository.completeIncoming(IncomingReceipt("replacement", id), otpAnalysis(), "", null, recoveredAt = 2))
        check(db.metadata().archivedIds(listOf(id)).isEmpty())
    }

    private suspend fun multipartStatus() {
        Room.inMemoryDatabaseBuilder(context, SmsMetadataDatabase::class.java).build().useDatabase { db ->
            val dao = db.metadata()
            val id = 29L
            check(dao.reserveSend(OutgoingRequest("multipart-fixture")) != -1L)
            check(dao.reserveSend(OutgoingRequest("multipart-fixture")) == -1L)
            dao.startSend("multipart-fixture", id, 3)
            check(dao.outgoingSmsId("multipart-fixture") == id)
            check(dao.recordSent(id, 0, true) == 1)
            check(dao.recordSent(id, 0, false) == 0)
            check(dao.pendingOutgoingUpdates(0, id, 1).single().let { !it.failed && !it.submitted })
            dao.recordSent(id, 1, true)
            dao.recordDelivery(id, 2, true)
            check(dao.pendingOutgoingUpdates(0, id, 1).single().let { it.submitted && !it.delivered })
            dao.recordDelivery(id, 1, false)
            check(dao.pendingOutgoingUpdates(0, id, 1).single().deliveryFailed)
            dao.finishOutgoingUpdates(listOf(id))
            check(dao.pendingOutgoingUpdates(0, id, 1).isEmpty())
            dao.reserveSend(OutgoingRequest("interrupted-fixture"))
            dao.startSend("interrupted-fixture", id + 1, 2)
            dao.failUnsubmittedParts(id + 1)
            check(dao.pendingOutgoingUpdates(id, id + 1, 1).single().failed)
        }
    }

    private suspend fun migrationPreservesArchive() {
        val directory = File(targetContext.cacheDir, "regression-migration").apply { mkdirs() }
        val isolated = object : ContextWrapper(targetContext) {
            override fun getApplicationContext() = this
            override fun getDatabasePath(name: String) = File(directory, File(name).name)
            override fun openOrCreateDatabase(
                name: String,
                mode: Int,
                factory: SQLiteDatabase.CursorFactory?,
                errorHandler: DatabaseErrorHandler?,
            ): SQLiteDatabase = super.openOrCreateDatabase(getDatabasePath(name).path, mode, factory, errorHandler)
        }
        val file = isolated.getDatabasePath("sms-metadata.db")
        SQLiteDatabase.deleteDatabase(file)
        try {
            SmsMetadataDatabase.open(isolated).useDatabase { db -> db.metadata().archive(ArchivedMessage(41, 5)) }
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { old ->
                old.execSQL("CREATE TABLE legacy_mms_fixture (id INTEGER PRIMARY KEY)")
                old.execSQL("INSERT INTO legacy_mms_fixture (id) VALUES (9)")
                old.version = 14
            }
            SmsMetadataDatabase.open(isolated).useDatabase { migrated ->
                check(migrated.metadata().archivedIds(listOf(41)) == listOf(41L))
                val sender = checkNotNull(spamSenderKey("+98 912 000 0000"))
                check(sender == spamSenderKey("۰۹۱۲۰۰۰۰۰۰۰"))
                check(!migrated.metadata().hasSpamSender(sender))
                migrated.metadata().addSpamSender(org.persiansms.app.data.sms.SpamSender(sender))
                check(migrated.metadata().hasSpamSender(sender))
                migrated.metadata().removeSpamSender(sender)
                check(!migrated.metadata().hasSpamSender(sender))
            }
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { migrated ->
                check(migrated.version == 16)
                migrated.rawQuery("SELECT id FROM legacy_mms_fixture", null).use {
                    check(it.moveToFirst() && it.getInt(0) == 9)
                }
            }
        } finally {
            SQLiteDatabase.deleteDatabase(file)
        }
    }

    private suspend fun settingsAndDrafts() {
        val file = File(targetContext.cacheDir, "regression-settings.preferences_pb")
        val writer = SupervisorJob()
        val reader = SupervisorJob()
        val settings = SettingsRepository(targetContext, PreferenceDataStoreFactory.create(
            scope = CoroutineScope(writer + Dispatchers.IO), produceFile = { file },
        ))
        val id = 987654L
        val draft = ThreadDraft("متن آزمایشی ۴۲")
        val filters = InboxFilters(order = InboxOrder.Oldest, read = InboxReadFilter.Unread, pinnedOnly = true)
        try {
            settings.saveThreadDraft(id, draft)
            settings.setInboxFilters(filters)
            settings.openInboxFolder("Regression folder", create = true)
            check(settings.addThreadsToFolder("Regression folder", setOf(id)))
            check(settings.renameInboxFolder("Regression folder", "Renamed regression folder"))
            writer.cancelAndJoin()
            val reopened = SettingsRepository(targetContext, PreferenceDataStoreFactory.create(
                scope = CoroutineScope(reader + Dispatchers.IO), produceFile = { file },
            ))
            check(reopened.loadThreadDraft(id) == draft)
            check(reopened.inboxPreferences.first().filters == filters)
            check(reopened.inboxPreferences.first().categories[id] == "Renamed regression folder")
            reopened.deleteInboxFolder("Renamed regression folder")
            check(id !in reopened.inboxPreferences.first().categories)
            check(reopened.loadThreadDraft(id) == draft)
        } finally {
            withContext(NonCancellable) {
                writer.cancelAndJoin()
                reader.cancelAndJoin()
                file.delete()
            }
        }
    }

    private suspend fun adaptiveFeedback() = withRepository { db, repository ->
        repository.setHistory(false)
        val body = "پیشنهاد ویژه خرید کفش ورزشی و پوشاک زمستانی با تخفیف ۴۰ درصد. همین حالا سفارش دهید https://example.invalid"
        val row = SmsMessageRow(71, 1, "1000", body, 1, false, SmsDelivery.Received)
        val analysis = OfflineMessageClassifier.analyze(body, row.address)
        repository.learnFromRows(listOf(row), spam = true)
        check(repository.state.first().rules.single().filters)
        repository.learnFromRows(listOf(row), spam = false)
        check(repository.state.first().rules.single().protects)
        check(!repository.completeIncoming(IncomingReceipt("promo-veto", 73), analysis, row.address, 3))
        check(db.metadata().archivedIds(listOf(73)).isEmpty())
    }

    @Suppress("DEPRECATION")
    private fun platformDeclarations() {
        val context = targetContext
        val info = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or PackageManager.GET_SERVICES or
                PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS or PackageManager.MATCH_DISABLED_COMPONENTS,
        )
        val prefix = "${context.packageName}."
        val activities = info.activities.orEmpty().filter { it.exported }.associate { it.name.removePrefix(prefix) to it.permission }
        check(activities == mapOf(
            "PersianLauncher" to null,
            "EnglishLauncher" to null,
            "DeviceLanguageLauncher" to null,
            "ComposeSmsActivity" to null,
            "androidx.compose.ui.tooling.PreviewActivity" to Manifest.permission.DUMP,
        ))
        val receivers = info.receivers.orEmpty().filter { it.name.startsWith(prefix) && it.exported }
            .associate { it.name.removePrefix(prefix) to it.permission }
        check(receivers == mapOf(
            "sms.SmsDeliverReceiver" to Manifest.permission.BROADCAST_SMS,
            "sms.SmsRoleCompatibilityReceiver" to Manifest.permission.BROADCAST_WAP_PUSH,
            "sms.SmsRoleChangeReceiver" to Manifest.permission.BROADCAST_SMS,
        ))
        val services = info.services.orEmpty().filter { it.name.startsWith(prefix) && it.exported }
            .associate { it.name.removePrefix(prefix) to it.permission }
        check(services == mapOf("sms.RespondViaMessageService" to Manifest.permission.SEND_RESPOND_VIA_MESSAGE))
        val providers = info.providers.orEmpty()
        check(providers.none { it.exported })
        check(providers.filter { it.grantUriPermissions }.map { it.authority } == listOf("${context.packageName}.diagnostics"))
        check(Manifest.permission.INTERNET !in info.requestedPermissions.orEmpty())
        check(checkNotNull(info.applicationInfo).flags and ApplicationInfo.FLAG_ALLOW_BACKUP == 0)
    }

    private fun encryptedBackup() {
        val vector = backupKeyApi24("password".toCharArray(), "salt".toByteArray(), rounds = 2)
        check(vector.joinToString("") { "%02x".format(it) } ==
            "ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43")
        val password = "رمز پشتیبان آزمایشی".toCharArray()
        val writer = SmsBackupEncryption.create(password)
        val message = """{"body":"پیام آزمایشی"}"""
        val first = writer.encrypt(message)
        val end = writer.encrypt("""{"end":1}""")
        check(!first.contains("آزمایشی"))
        val reader = SmsBackupEncryption.open(writer.header, password)
        check(reader.decrypt(first) == message)
        check(reader.decrypt(end) == """{"end":1}""")
        val reordered = SmsBackupEncryption.open(writer.header, password)
        check(runCatching { reordered.decrypt(end) }.exceptionOrNull() is javax.crypto.AEADBadTagException)
        val wrongPassword = SmsBackupEncryption.open(writer.header, "Incorrect password".toCharArray())
        check(runCatching { wrongPassword.decrypt(first) }.exceptionOrNull() is javax.crypto.AEADBadTagException)
        password.fill('\u0000')
    }

    private fun composeAndClipboardLimits() {
        val backup = SmsBackupMessage("+15550100101", "متن آزمایشی\nSecond line", 41, 12, 1, false, -1, spam = true)
        check(SmsBackupMessage.decode(org.json.JSONObject(backup.encode())) == backup)
        check(runCatching { SmsBackupMessage.decode(org.json.JSONObject(backup.copy(type = 4).encode())) }.isFailure)
        val text = "متن آزمایشی ۴۲"
        val request = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", "+15550100101", null))
            .putExtra(Intent.EXTRA_TEXT, text)
        check(SmsComposeRequest.from(request)?.body == text)
        check(SmsComposeRequest.from(Intent(request).setAction(Intent.ACTION_VIEW)) == null)
        check(SmsComposeRequest.from(Intent(request).putExtra(Intent.EXTRA_TEXT, "x".repeat(MAX_OUTGOING_SMS_LENGTH + 1))) == null)
        val clip = sensitiveClip("Synthetic code", "۱۲۳۴۵۶")
        check(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true)
        check(clip.getItemAt(0).text == "۱۲۳۴۵۶")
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

internal inline fun <D : RoomDatabase, R> D.useDatabase(block: (D) -> R): R = try {
    block(this)
} finally {
    close()
}
