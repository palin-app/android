package org.persiansms.app.sms

import org.persiansms.app.data.ConversationWallpapers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.util.Calendar
import android.icu.util.GregorianCalendar
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.ArchivedPosition
import org.persiansms.app.data.sms.SeekPagingSource
import org.persiansms.app.data.sms.SeekWindow
import org.persiansms.app.data.sms.SpamSender
import org.persiansms.app.data.sms.seekPages

internal data class DailyInboxCounts(val messages: Int, val spam: Int)
internal data class DailyInboxSummary(val dayStart: Long, val counts: DailyInboxCounts? = null)
internal const val MAX_INBOX_UNREAD_BADGE = 999

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
internal class SmsServices private constructor(context: Context) {
    val access = SmsAccessManager(context)
    private val database = SmsMetadataDatabase.open(context)
    private val classificationLock = Mutex()
    val historyScanScheduler = HistoryScanScheduler(context)
    val metadata = database.metadata()
    val provider = SmsProvider(context)
    val backup by lazy { SmsBackup(context.contentResolver, provider, metadata, access, classificationLock) }
    val contacts = SmsContacts(context)
    val spamSenders = metadata.observeSpamSenders()
    val settings = SettingsRepository(context)
    val wallpapers = ConversationWallpapers.get(context)
    val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val adaptiveSpam = AdaptiveSpamRepository(database, access, provider, contacts, classificationLock, background)
    val notifications = SmsNotifications(context, access, provider, metadata, contacts, settings)
    val transport = SmsTransport(
        context, access, provider, database, notifications, classificationLock, adaptiveSpam,
        historyScanScheduler = historyScanScheduler,
    )
    val bulkUnsubscribe by lazy { BulkUnsubscribeRepository(context, database, access, provider, transport) }
    val blockedNumbers by lazy { SmsBlockedNumbers(context) }
    val providerChanges = provider.changes().shareIn(background, SharingStarted.WhileSubscribed(), replay = 1)
    private val archiveChanges = database.invalidationTracker.createFlow("archive", emitInitialState = false)
        .catch { if (it is CancellationException) throw it }
        .map { Unit }
        .conflate()
        .transform { change ->
            emit(change)
            delay(ARCHIVE_REFRESH_INTERVAL_MILLIS)
        }
        .shareIn(background, SharingStarted.WhileSubscribed())
    val messageChanges = merge(providerChanges, archiveChanges)
    val paging = SmsPagingRepository(
        provider, metadata, contacts, merge(providerChanges.drop(1), archiveChanges), background, classificationLock,
    )
    val classification = ClassificationRepository(
        database, access, provider, contacts, classificationLock, background, adaptiveSpam, historyScanScheduler,
    )
    val roleChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val notificationRefresh = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val observedAccess = MutableStateFlow<SmsAccess?>(null)
    private val inboxDays = callbackFlow {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                trySend(InboxDay.today())
            }
        }
        val filter = IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        trySend(InboxDay.today())
        awaitClose { context.unregisterReceiver(receiver) }
    }.distinctUntilChanged()

    init {
        background.launch {
            if (observedAccess.value == null) observedAccess.compareAndSet(null, access.snapshot())
        }
        background.launch {
            try {
                wallpapers.prune(settings)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            }
        }
        adaptiveSpam.schedule()
        background.launch {
            observedAccess.filterNotNull().map { it.contacts }.distinctUntilChanged().collectLatest { allowed ->
                contacts.updatePermission()
                if (allowed) contacts.observeChanges().collect {}
            }
        }
        background.launch {
            observedAccess.filterNotNull().map { it.read && it.contacts }.distinctUntilChanged().flatMapLatest { enabled ->
                if (enabled) {
                    contacts.revision
                        .debounce(CONTACT_REVIEW_DELAY_MILLIS)
                        .map { contacts.savedNumbers() }
                } else flowOf(null)
            }.distinctUntilChanged().collectLatest { saved ->
                if (saved.isNullOrEmpty()) return@collectLatest
                try {
                    classification.restoreSavedContacts(saved)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
                }
        }
        background.launch {
            var contactRevision = contacts.revision.value
            observedAccess.filterNotNull().map { it.held && it.read }.distinctUntilChanged().flatMapLatest { readable ->
                if (readable) {
                    merge(messageChanges, notificationRefresh, contacts.revision.drop(1).map { Unit })
                } else flowOf(Unit)
            }
                .conflate().collect {
                try {
                    val revision = contacts.revision.value
                    notifications.reconcile(refresh = revision != contactRevision)
                    contactRevision = revision
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
        }
    }

    fun updateNotificationAccess(state: SmsAccess = access.snapshot()) {
        contacts.updatePermission()
        observedAccess.value = state
        notificationRefresh.tryEmit(Unit)
        if (state.read) adaptiveSpam.schedule()
    }

    fun dailyInboxSummary() = inboxDays.flatMapLatest { day ->
        messageChanges
            .conflate()
            .map {
                val counts = try {
                    countIncoming(day)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    null
                }
                DailyInboxSummary(day.start, counts)
            }
            .onStart { emit(DailyInboxSummary(day.start)) }
            .distinctUntilChanged()
    }

    fun dailyInboxMessages(spam: Boolean) = inboxDays.flatMapLatest { day ->
        seekPages(merge(providerChanges.drop(1), archiveChanges)) {
            SeekPagingSource(keyOf = SmsMessageRow::key) { boundary, newer, inclusive, limit ->
                withContext(Dispatchers.IO) {
                    var cursor = boundary
                    var include = inclusive
                    val results = ArrayList<SmsMessageRow>(limit)
                    while (results.size < limit) {
                        val (rows, scoped) = classificationLock.withLock {
                            val page = provider.messageWindow(
                                cursor, newer, include, limit, incomingDates = day.start..<day.end,
                            )
                            val archived = dailyArchivedIds(page.map { ArchivedPosition(it.id, it.date) })
                            page to page.filter { (it.id in archived) == spam }
                        }
                        results += scoped.take(limit - results.size)
                        if (rows.size < limit) break
                        cursor = rows.last().key
                        include = false
                    }
                    SeekWindow(results)
                }
            }
        }
    }

    fun inboxUnreadCounts() = messageChanges.conflate().map { readInboxUnread() }.filterNotNull().distinctUntilChanged()

    private suspend fun readInboxUnread(): Int? = try {
        countInboxUnread()
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        null
    }

    private suspend fun countInboxUnread(): Int = withContext(Dispatchers.IO) {
        val through = provider.latestSmsId()
        var after = 0L
        var count = 0
        while (after < through && count <= MAX_INBOX_UNREAD_BADGE) {
            val rows = classificationLock.withLock {
                val batch = provider.unreadWindow(null, null, after, 100, through)
                if (batch.isNotEmpty()) {
                    val archived = metadata.archivedIds(batch.map(UnreadSms::id)).toHashSet()
                    count += batch.count { it.id !in archived }
                }
                batch
            }
            if (rows.isEmpty()) break
            after = rows.last().id
        }
        count.coerceAtMost(MAX_INBOX_UNREAD_BADGE + 1)
    }

    private suspend fun countIncoming(day: InboxDay): DailyInboxCounts = withContext(Dispatchers.IO) {
        val through = provider.latestSmsId()
        var after = 0L
        var messages = 0
        var spam = 0
        while (after < through) {
            val positions = classificationLock.withLock {
                val page = provider.incomingPositions(day.start, day.end, after, through, 100)
                if (page.isNotEmpty()) {
                    val archived = dailyArchivedIds(page).size
                    spam += archived
                    messages += page.size - archived
                }
                page
            }
            if (positions.isEmpty()) break
            after = positions.last().smsId
        }
        DailyInboxCounts(messages, spam)
    }

    private suspend fun dailyArchivedIds(positions: List<ArchivedPosition>): Set<Long> {
        if (positions.isEmpty()) return emptySet()
        val dates = positions.associate { it.smsId to it.smsDate }
        return database.adaptiveSpam().archives(dates.keys.toList())
            .filter { it.smsDate == null || it.smsDate == dates[it.smsId] }.mapTo(HashSet(), ArchivedMessage::smsId)
    }

    suspend fun threadReplyContext(threadId: Long): SmsReplyContext? = classificationLock.withLock {
        provider.threadReplyContext(threadId, metadata::archivedIds)
    }

    suspend fun singleThreadSim(threadId: Long): Int? =
        provider.singleThreadSim(threadId, metadata::archivedIds)

    private suspend fun hasSpamSender(address: String): Boolean =
        spamSenderKey(address)?.let { metadata.hasSpamSender(it) } == true

    suspend fun setSpamSender(address: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val sender = requireNotNull(spamSenderKey(address))
        classificationLock.withLock {
            check(access.snapshot().read)
            database.withTransaction {
                if (enabled) metadata.addSpamSender(SpamSender(sender)) else metadata.removeSpamSender(sender)
                val through = provider.latestSmsId()
                val now = System.currentTimeMillis()
                var after = 0L
                while (after < through) {
                    val page = provider.senderPositions(after, through, 100)
                    if (page.isEmpty()) break
                    val matching = page.filter { spamSenderKey(it.second) == sender }.map { it.first }
                    if (matching.isNotEmpty()) {
                        if (enabled) {
                            metadata.archiveAll(matching.map { ArchivedMessage(it.smsId, now, it.smsDate, ArchivedMessage.SENDER_RULE) })
                        } else {
                            metadata.unarchiveSenderRows(matching.map(ArchivedPosition::smsId))
                        }
                    }
                    after = page.last().first.smsId
                }
            }
        }
        notifications.reconcile()
    }

    suspend fun changeConversationSpam(threads: Set<Long>, spam: Boolean): Boolean = classificationLock.withLock {
        val saved = if (spam) contacts.savedNumbers() ?: return@withLock false else emptySet()
        val now = System.currentTimeMillis()
        var allMoved = true
        var movedCount = 0L
        var firstMoved: Long? = null
        database.withTransaction {
            forEachThreadBatch(threads, inSpam = !spam) { positions ->
                val ids = if (spam) {
                    val eligible = provider.messagesByIds(positions.map(ArchivedPosition::smsId)).values.filterNot {
                        saved.containsContact(it.address)
                    }
                    allMoved = allMoved && eligible.size == positions.size
                    metadata.archiveAll(eligible.map { ArchivedMessage(it.id, now, it.date, ArchivedMessage.MANUAL) })
                    eligible.map(SmsMessageRow::id)
                } else {
                    provider.messagesByIds(positions.map(ArchivedPosition::smsId)).values
                        .filterNot { hasSpamSender(it.address) }.map(SmsMessageRow::id).also {
                            allMoved = allMoved && it.size == positions.size
                            if (it.isNotEmpty()) metadata.restore(it)
                        }
                }
                movedCount += ids.size
                if (firstMoved == null) firstMoved = ids.firstOrNull()
                adaptiveSpam.recordManual(ids, spam)
            }
            if (movedCount == 1L && firstMoved != null) {
                adaptiveSpam.learnFrom(provider.incomingMessages(listOf(checkNotNull(firstMoved))).values, spam)
            }
        }
        if (movedCount == 1L) adaptiveSpam.schedule()
        if (spam) notifications.reconcile()
        allMoved
    }

    suspend fun changeMessageSpam(threadId: Long, ids: Set<Long>, spam: Boolean) = classificationLock.withLock {
        val now = System.currentTimeMillis()
        database.withTransaction {
            for (batch in ids.chunked(100)) {
                val archived = metadata.archivedIds(batch).toHashSet()
                val rows = provider.messagesByIds(batch).values.filter {
                    it.threadId == threadId && (it.id in archived) != spam
                }
                if (rows.isEmpty()) continue
                if (spam) {
                    val moved = rows.map(SmsMessageRow::id)
                    metadata.archiveAll(rows.map { ArchivedMessage(it.id, now, it.date, ArchivedMessage.MANUAL) })
                    adaptiveSpam.recordManual(moved, spam = true)
                    adaptiveSpam.learnFrom(provider.incomingMessages(moved).values, spam = true)
                } else {
                    val restoredIds = rows.filterNot { hasSpamSender(it.address) }.map(SmsMessageRow::id)
                    if (restoredIds.isEmpty()) continue
                    metadata.restore(restoredIds)
                    adaptiveSpam.recordManual(restoredIds, spam = false)
                    adaptiveSpam.learnFrom(provider.incomingMessages(restoredIds).values, spam = false)
                }
            }
        }
        adaptiveSpam.schedule()
        if (spam) notifications.reconcile()
    }

    suspend fun markRead(threadId: Long, ids: Set<Long>, spam: Boolean) = classificationLock.withLock {
        for (batch in ids.chunked(100)) {
            val archived = metadata.archivedIds(batch).toHashSet()
            provider.markRead(threadId, batch.filter { (it in archived) == spam }.toSet())
        }
    }

    suspend fun markThreadRead(threadId: Long, spam: Boolean) = markThreadsRead(setOf(threadId), spam)

    suspend fun markInboxThreadsRead(threads: Set<Long>) = markThreadsRead(threads, spam = false)

    private suspend fun markThreadsRead(threads: Set<Long>, spam: Boolean) = classificationLock.withLock {
        access.requireSmsWrite()
        val through = provider.latestSmsId()
        for (threadsBatch in threads.chunked(100)) {
            var after = 0L
            while (after < through) {
                val batch = provider.unreadWindow(threadsBatch, null, after, 100, through, includeOutgoing = true)
                    .map(UnreadSms::id)
                if (batch.isEmpty()) break
                val archived = metadata.archivedIds(batch).toHashSet()
                provider.markRead(batch.filter { (it in archived) == spam })
                if (batch.size < 100) break
                after = batch.last()
            }
        }
    }

    suspend fun markInboxMessagesUnread(targets: List<UnreadSms>) = classificationLock.withLock {
        for (batch in targets.chunked(100)) {
            val archived = metadata.archivedIds(batch.map(UnreadSms::id)).toHashSet()
            batch.filterNot { it.id in archived }.forEach { provider.markUnread(it.threadId, it.id) }
        }
    }

    suspend fun forgetRemovedThreads(threads: Set<Long>) {
        val removed = classificationLock.withLock { threads.filter { provider.threadAddress(it) == null }.toSet() }
        if (removed.isNotEmpty()) wallpapers.forgetThreads(removed, settings)
    }

    suspend fun failedSms(id: Long): SmsMessageRow? = withContext(Dispatchers.IO) {
        provider.get(id)?.takeIf { it.delivery == SmsDelivery.Failed || it.delivery == SmsDelivery.DeliveryFailed }
    }

    suspend fun isBulkUnsubscribeSms(id: Long): Boolean =
        metadata.outgoingRequestKey(id)?.startsWith(BULK_UNSUBSCRIBE_PREFIX) == true

    suspend fun deleteInboxThreads(threads: Set<Long>) = classificationLock.withLock {
        access.requireSmsWrite()
        forEachThreadBatch(threads, inSpam = false) {
            access.requireSmsWrite()
            provider.deleteMessages(it.map(ArchivedPosition::smsId))
        }
    }

    suspend fun deleteInboxMessages(threadId: Long, ids: Set<Long>) = classificationLock.withLock {
        for (batch in ids.chunked(100)) {
            val archived = metadata.archivedIds(batch).toHashSet()
            access.requireSmsWrite()
            provider.deleteMessages(threadId, batch.filterNot(archived::contains).toSet())
        }
    }

    private suspend fun forEachThreadBatch(
        threads: Set<Long>,
        inSpam: Boolean,
        consume: suspend (List<ArchivedPosition>) -> Unit,
    ) {
        val through = provider.latestSmsId()
        for (chunk in threads.chunked(100)) {
            var after = 0L
            while (after < through) {
                val positions = provider.threadPositions(chunk, after, through, 100)
                if (positions.isEmpty()) break
                val archived = metadata.archivedIds(positions.map(ArchivedPosition::smsId)).toHashSet()
                val scoped = positions.filter { (it.smsId in archived) == inSpam }
                if (scoped.isNotEmpty()) consume(scoped)
                if (positions.size < 100) break
                after = positions.last().smsId
            }
        }
    }

    private data class InboxDay(val start: Long, val end: Long) {
        companion object {
            fun today(): InboxDay {
                val now = System.currentTimeMillis()
                fun midnight(offset: Int) = GregorianCalendar().apply {
                    timeInMillis = now
                    setRepeatedWallTimeOption(Calendar.WALLTIME_FIRST)
                    setSkippedWallTimeOption(Calendar.WALLTIME_NEXT_VALID)
                    add(Calendar.DAY_OF_MONTH, offset)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                return InboxDay(midnight(0), midnight(1))
            }
        }
    }

    companion object {
        private const val ARCHIVE_REFRESH_INTERVAL_MILLIS = 750L
        private const val CONTACT_REVIEW_DELAY_MILLIS = 750L
        @Volatile private var instance: SmsServices? = null

        fun get(context: Context): SmsServices = instance ?: synchronized(this) {
            instance ?: SmsServices(context.applicationContext).also { instance = it }
        }
    }
}
