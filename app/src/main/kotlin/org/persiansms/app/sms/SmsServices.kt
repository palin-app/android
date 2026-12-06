package org.persiansms.app.sms

import org.persiansms.app.data.ConversationWallpapers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.util.Calendar
import android.icu.util.GregorianCalendar
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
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
import org.persiansms.app.diagnostics.performance.Perf

internal data class DailyInboxCounts(val messages: Int, val spam: Int)
internal data class DailyInboxSummary(val dayStart: Long, val counts: DailyInboxCounts? = null)
internal data class MarkAllReadResult(val changed: Int, val unreadRemaining: Boolean)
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
    private val initialChange = SmsChange(SmsChangeOrigin.Provider, SmsChangeType.Initial)
    private val appReadChanges = MutableSharedFlow<SmsChange>(extraBufferCapacity = 8)
    private val countRevision = MutableStateFlow(CountRevision())
    private val dailyCountLock = Mutex()
    private val unreadCountLock = Mutex()
    private var lastDailyCount: Pair<DailyCountKey, DailyInboxCounts>? = null
    private var lastUnreadCount: Pair<UnreadCountKey, Int>? = null
    private val providerChanges = provider.changes(onMutation = { invalidateCounts() })
        .onEach { if (it.isInitial) setCountObserver(provider = true, active = true) }
        .onCompletion { setCountObserver(provider = true, active = false) }
        .filter { !it.isInitial }
    private val archiveChanges = kotlinx.coroutines.flow.flow {
        var initial = true
        database.invalidationTracker.createFlow("archive").collect {
            if (initial) {
                initial = false
                setCountObserver(provider = false, active = true)
            } else {
                invalidateCounts()
                emit(SmsChange(SmsChangeOrigin.Archive, SmsChangeType.Routing))
            }
        }
    }.catch { if (it is CancellationException) throw it }
        .onCompletion { setCountObserver(provider = false, active = false) }
        .conflate()
        .transform { change ->
            emit(change)
            delay(ARCHIVE_REFRESH_INTERVAL_MILLIS)
        }
    private val messageChanges = merge(providerChanges, archiveChanges, appReadChanges)
        .shareIn(background, SharingStarted.WhileSubscribed())
    private val historyChanges = messageChanges.coalesceSmsChanges(120)
        .shareIn(background, SharingStarted.WhileSubscribed())
    val paging = SmsPagingRepository(provider, metadata, contacts, messageChanges, historyChanges, background, classificationLock)
    val classification = ClassificationRepository(
        database, access, provider, contacts, classificationLock, background, adaptiveSpam, historyScanScheduler,
    )
    val roleChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val notificationRefresh = MutableSharedFlow<SmsChange>(extraBufferCapacity = 1)
    private val manualNotificationRefresh = Channel<NotificationRefresh>(Channel.BUFFERED)
    private val observedAccess = MutableStateFlow<SmsAccess?>(null)
    val inboxDays = callbackFlow {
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
    }.stateIn(background, SharingStarted.Eagerly, null)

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
            observedAccess.filterNotNull().map { it.read }.distinctUntilChanged().collectLatest { read ->
                if (read) messageChanges.collect {}
            }
        }
        background.launch {
            var contactRevision = contacts.revision.value
            val automaticRefresh = observedAccess.filterNotNull().map { it.held && it.read }
                .distinctUntilChanged().flatMapLatest { readable ->
                    if (readable) {
                        merge(
                            messageChanges,
                            notificationRefresh,
                            contacts.revision.drop(1).map { GLOBAL_NOTIFICATION_CHANGE },
                        ).onStart { emit(GLOBAL_NOTIFICATION_CHANGE) }
                    } else flowOf(GLOBAL_NOTIFICATION_CHANGE)
                }.map { NotificationRefresh(it) }
            merge(automaticRefresh, manualNotificationRefresh.receiveAsFlow())
                .drainChanges(120, NotificationRefresh::merge) { batch ->
                    try {
                        val change = batch.change
                        if (change.origin == SmsChangeOrigin.Archive || change.origin == SmsChangeOrigin.Mixed) {
                            classificationLock.withLock {}
                        }
                        val revision = contacts.revision.value
                        val refresh = revision != contactRevision
                        notifications.reconcile(refresh = refresh, threads = change.threadIds.takeUnless { refresh })
                        contactRevision = revision
                        batch.completions.forEach { it.complete(Unit) }
                    } catch (error: Exception) {
                        batch.completions.forEach { it.completeExceptionally(error) }
                        if (error is CancellationException) currentCoroutineContext().ensureActive()
                    }
                }
        }
    }

    private data class NotificationRefresh(
        val change: SmsChange,
        val completions: List<CompletableDeferred<Unit>> = emptyList(),
    ) {
        fun merge(other: NotificationRefresh) = NotificationRefresh(
            change.merge(other.change), completions + other.completions,
        )
    }

    private suspend fun awaitRoutingNotifications(threads: Set<Long>?) {
        val completion = CompletableDeferred<Unit>()
        val request = NotificationRefresh(
            SmsChange(SmsChangeOrigin.App, SmsChangeType.Routing, threadIds = threads),
            listOf(completion),
        )
        if (!manualNotificationRefresh.trySend(request).isSuccess) {
            background.launch { manualNotificationRefresh.send(request) }
        }
        completion.await()
    }

    fun updateNotificationAccess(state: SmsAccess = access.snapshot()) {
        contacts.updatePermission()
        val previous = observedAccess.getAndUpdate { state }
        if (previous?.read != state.read || previous?.held != state.held) {
            countRevision.update { it.copy(access = it.access + 1) }
        }
        if (previous?.held != state.held || previous?.read != state.read) {
            notificationRefresh.tryEmit(GLOBAL_NOTIFICATION_CHANGE)
        }
        if (state.read) adaptiveSpam.schedule()
    }

    private fun invalidateCounts(readOnly: Boolean = false) {
        countRevision.update { it.copy(daily = it.daily + if (readOnly) 0 else 1, unread = it.unread + 1) }
    }

    private fun setCountObserver(provider: Boolean, active: Boolean) {
        countRevision.update {
            if (provider && it.provider == active || !provider && it.archive == active) it else
                it.copy(provider = if (provider) active else it.provider, archive = if (provider) it.archive else active,
                    daily = it.daily + 1, unread = it.unread + 1)
        }
    }

    fun dailyInboxSummary() = inboxDays.filterNotNull().flatMapLatest { day ->
        countRequests { it.dailyKey(day) }
            .map { key ->
                val counts = dailyCountLock.withLock {
                    val current = { observedAccess.value?.read == true && countRevision.value.dailyKey(day) == key }
                    when {
                        !current() -> null
                        key.cacheable && lastDailyCount?.first == key -> lastDailyCount?.second
                        else -> {
                            val count = try {
                                countIncoming(day, current)
                            } catch (error: Exception) {
                                if (error is CancellationException) throw error
                                null
                            }
                            if (count != null && current() && inboxDays.value == day) {
                                if (key.cacheable) lastDailyCount = key to count
                                count
                            } else null
                        }
                    }
                }
                DailyInboxSummary(day.start, counts)
            }.onStart { emit(DailyInboxSummary(day.start)) }
    }.distinctUntilChanged()

    private fun <K> countRequests(keyOf: (CountRevision) -> K): Flow<K> =
        countRevision.map(keyOf).distinctUntilChanged().conflate()
            .map {
                delay(COUNT_REFRESH_INTERVAL_MILLIS)
                keyOf(countRevision.value)
            }.distinctUntilChanged()

    private data class CountRevision(
        val daily: Long = 0,
        val unread: Long = 0,
        val access: Long = 0,
        val provider: Boolean = false,
        val archive: Boolean = false,
    ) {
        fun dailyKey(day: InboxDay) = DailyCountKey(day, daily, access, provider && archive)
        fun unreadKey() = UnreadCountKey(unread, access, provider && archive)
    }

    private data class DailyCountKey(val day: InboxDay, val revision: Long, val access: Long, val cacheable: Boolean)
    private data class UnreadCountKey(val revision: Long, val access: Long, val cacheable: Boolean)

    fun readMetadataChanges(threadId: Long) = messageChanges
        .filter { it.affectsThread(threadId) && (!it.isAppReadStatus || it.readValue != true) }

    fun dailyInboxMessages(spam: Boolean, day: InboxDay, active: StateFlow<Boolean>) = PagingVisibility(active).let { visibility ->
        seekPages(visibility.changes(historyChanges.filter { !it.isAppReadStatus })) {
            val heads = LruCache<Long, SmsKey>(MAX_SMS_CHANGE_IDS)
            val windows = Mutex()
            SeekPagingSource(keyOf = SmsMessageRow::key, awaitReady = { visibility.await() }) { boundary, newer, inclusive, limit ->
                withContext(Dispatchers.IO) {
                    windows.withLock {
                        dailyConversationWindow(day, spam, heads, boundary, newer, inclusive, limit, visibility)
                    }
                }
            }
        }
    }

    private suspend fun dailyConversationWindow(
        day: InboxDay,
        spam: Boolean,
        heads: LruCache<Long, SmsKey>,
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        visibility: PagingVisibility,
    ): SeekWindow<SmsMessageRow> {
        var cursor = boundary
        var include = inclusive
        val excluded = LinkedHashSet<Long>()
        if (boundary != null) {
            for ((thread, head) in heads.snapshot()) {
                val position = compareValuesBy(head, boundary, SmsKey::date, SmsKey::id)
                if (position == 0 && !inclusive || position != 0 && (position > 0) != newer) excluded += thread
            }
        }
        while (true) {
            visibility.await()
            val (rows, scoped) = dailyMessageWindow(day, spam, cursor, newer, include, limit, excluded = excluded)
            if (cursor == null && !newer) {
                for (row in scoped) if (heads[row.threadId] == null) heads.put(row.threadId, row.key)
            } else {
                val missing = scoped.mapTo(LinkedHashSet(), SmsMessageRow::threadId).filter { heads[it] == null }
                resolveDailyHeads(day, spam, heads, missing, visibility)
            }
            val representatives = scoped.filter { heads[it.threadId] == it.key }
            val full = rows.size == limit
            if (representatives.isNotEmpty() || !full) return SeekWindow(representatives, hasMore = full)
            if (!newer) {
                for (row in scoped) if (heads[row.threadId] != null) excluded += row.threadId
                while (excluded.size > MAX_SMS_CHANGE_IDS) excluded.remove(excluded.first())
            }
            cursor = rows.last().key
            include = false
        }
    }

    private suspend fun resolveDailyHeads(
        day: InboxDay,
        spam: Boolean,
        heads: LruCache<Long, SmsKey>,
        missing: List<Long>,
        visibility: PagingVisibility,
    ) {
        val pending = missing.toMutableSet()
        var cursor: SmsKey? = null
        while (pending.isNotEmpty()) {
            visibility.await()
            val (rows, scoped) = dailyMessageWindow(day, spam, cursor, newer = false, inclusive = false, limit = 100, threads = pending)
            for (row in scoped) if (pending.remove(row.threadId)) heads.put(row.threadId, row.key)
            if (rows.size < 100) break
            cursor = rows.last().key
        }
    }

    private suspend fun dailyMessageWindow(
        day: InboxDay,
        spam: Boolean,
        cursor: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        threads: Collection<Long> = emptyList(),
        excluded: Collection<Long> = emptyList(),
    ): Pair<List<SmsMessageRow>, List<SmsMessageRow>> = classificationLock.withTimedRoutingLock {
        val rows = provider.messageWindow(
            cursor, newer, inclusive, limit, threadIds = threads, excludedThreads = excluded, incomingDates = day.start..<day.end,
        )
        val archived = dailyArchivedIds(rows.map { ArchivedPosition(it.id, it.date) })
        rows to rows.filter { it.threadId > 0 && (it.id in archived) == spam }
    }

    suspend fun dailyConversationRepresentative(row: SmsMessageRow, spam: Boolean, day: InboxDay): SmsMessageRow? =
        classificationLock.withTimedRoutingLock {
            if (!access.snapshot().read || inboxDays.value != day || row.date !in day.start..<day.end) return@withTimedRoutingLock null
            val latest = provider.messagesByIds(listOf(row.id))[row.id] ?: return@withTimedRoutingLock null
            if (latest.threadId != row.threadId || latest.date != row.date || latest.delivery != SmsDelivery.Received) {
                return@withTimedRoutingLock null
            }
            val archived = dailyArchivedIds(listOf(ArchivedPosition(latest.id, latest.date))).isNotEmpty()
            latest.takeIf { archived == spam }
        }

    fun threadContextChanges(threadId: Long) = messageChanges.onSubscription { emit(initialChange) }
        .filter { !it.isAppReadStatus && it.affectsThread(threadId) }
        .coalesceSmsChanges(120)

    fun inboxUnreadCounts() = countRequests(CountRevision::unreadKey)
        .map { key ->
            unreadCountLock.withLock {
                val current = { observedAccess.value?.read == true && countRevision.value.unreadKey() == key }
                when {
                    !current() -> null
                    key.cacheable && lastUnreadCount?.first == key -> lastUnreadCount?.second
                    else -> {
                        val count = try {
                            countInboxUnread(current)
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            null
                        }
                        if (count != null && current()) {
                            if (key.cacheable) lastUnreadCount = key to count
                            count
                        } else null
                    }
                }
            }
        }.filterNotNull().distinctUntilChanged()

    private suspend fun countInboxUnread(current: () -> Boolean): Int? = withContext(Dispatchers.IO) {
        if (!current()) return@withContext null
        val through = provider.latestSmsId()
        var after = 0L
        var count = 0
        while (after < through && count <= MAX_INBOX_UNREAD_BADGE) {
            val rows = classificationLock.withLock {
                if (!current()) return@withContext null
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

    private suspend fun countIncoming(day: InboxDay, current: () -> Boolean): DailyInboxCounts? = withContext(Dispatchers.IO) {
        if (!current()) return@withContext null
        val through = provider.latestSmsId()
        var after = 0L
        var messages = 0
        var spam = 0
        while (after < through) {
            val positions = classificationLock.withLock {
                if (!current()) return@withContext null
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

    suspend fun threadReplyContext(threadId: Long): SmsReplyContext? = classificationLock.withTimedRoutingLock {
        provider.threadReplyContext(threadId, metadata::archivedIds)
    }

    suspend fun singleThreadSim(threadId: Long): Int? =
        provider.singleThreadSim(threadId, metadata::archivedIds)

    private suspend fun hasSpamSender(address: String): Boolean =
        spamSenderKey(address)?.let { metadata.hasSpamSender(it) } == true

    suspend fun setSpamSender(address: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val sender = requireNotNull(spamSenderKey(address))
        var affectedMessages = false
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
                        affectedMessages = true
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
        if (affectedMessages) awaitRoutingNotifications(threads = null)
    }

    suspend fun changeConversationSpam(threads: Set<Long>, spam: Boolean): Boolean {
        var affectedThreads: MutableSet<Long>? = HashSet()
        val allMoved = classificationLock.withLock {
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
                        affectedThreads?.let { scope ->
                            for (row in eligible) scope.add(row.threadId)
                            if (scope.size > MAX_SMS_CHANGE_IDS) affectedThreads = null
                        }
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
            allMoved
        }
        if (spam && affectedThreads?.isEmpty() != true) awaitRoutingNotifications(affectedThreads)
        return allMoved
    }

    suspend fun changeMessageSpam(threadId: Long, ids: Set<Long>, spam: Boolean) {
        var archivedMessages = false
        classificationLock.withLock {
            val now = System.currentTimeMillis()
            database.withTransaction {
                for (batch in ids.chunked(100)) {
                    val archived = metadata.archivedIds(batch).toHashSet()
                    val rows = provider.messagesByIds(batch).values.filter {
                        it.threadId == threadId && (it.id in archived) != spam
                    }
                    if (rows.isEmpty()) continue
                    if (spam) {
                        archivedMessages = true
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
        }
        if (archivedMessages) awaitRoutingNotifications(setOf(threadId))
    }

    suspend fun markRead(threadId: Long, keys: List<SmsKey>, spam: Boolean): SmsReadResult =
        collectReadMutations { mutations ->
            access.requireSmsWrite()
            val changed = LinkedHashSet<SmsKey>()
            val read = LinkedHashSet<SmsKey>()
            val unavailable = LinkedHashSet<SmsKey>()
            for (batch in keys.chunked(100)) {
                classificationLock.withTimedRoutingLock {
                    access.requireSmsWrite()
                    val states = provider.readStates(threadId, batch)
                    val archived = metadata.archivedIds(batch.map(SmsKey::id)).toHashSet()
                    val unread = batch.filter { key ->
                        when {
                            key !in states || (key.id in archived) != spam -> {
                                unavailable.add(key)
                                false
                            }
                            states[key] == true -> {
                                read.add(key)
                                false
                            }
                            else -> true
                        }
                    }
                    if (unread.isEmpty()) return@withTimedRoutingLock
                    val writes = provider.markReadIdentities(unread.map { UnreadSms(it.id, threadId, it.date) })
                    mutations.add(writes, unread.map(SmsKey::id), listOf(threadId))
                    if (writes == unread.size) {
                        changed.addAll(unread)
                        read.addAll(unread)
                    } else {
                        val verified = provider.readStates(threadId, unread)
                        for (key in unread) {
                            if (verified[key] == true) read.add(key)
                            else if (key !in verified) unavailable.add(key)
                        }
                    }
                }
            }
            SmsReadResult(changed, read, unavailable)
        }

    suspend fun markThreadRead(threadId: Long, spam: Boolean, tracked: Set<SmsKey>): SmsReadResult =
        collectReadMutations { mutations ->
            val changed = markThreadsRead(setOf(threadId), spam, mutations, tracked)
            val read = LinkedHashSet<SmsKey>()
            val unavailable = LinkedHashSet<SmsKey>()
            for (batch in tracked.chunked(100)) {
                classificationLock.withTimedRoutingLock {
                    access.requireSmsWrite()
                    val states = provider.readStates(threadId, batch)
                    val archived = metadata.archivedIds(batch.map(SmsKey::id)).toHashSet()
                    for (key in batch) {
                        if (key !in states || (key.id in archived) != spam) unavailable.add(key)
                        else if (states[key] == true) read.add(key)
                    }
                }
            }
            SmsReadResult(changed, read, unavailable)
        }

    suspend fun markAllRead(): MarkAllReadResult = withContext(Dispatchers.IO) {
        collectReadMutations { mutations ->
            access.requireSmsWrite()
            val through = provider.latestSmsId()
            var after = 0L
            var unreadRemaining = false
            while (after < through) {
                currentCoroutineContext().ensureActive()
                val rows = classificationLock.withTimedRoutingLock {
                    access.requireSmsWrite()
                    val batch = provider.unreadWindow(
                        null, null, after, 100, through, includeOutgoing = true, includeDate = true, includeUnassigned = true,
                    )
                    if (batch.isNotEmpty()) {
                        val changed = provider.markReadIdentities(batch)
                        mutations.add(changed, batch.map(UnreadSms::id), batch.map(UnreadSms::threadId))
                        if (!unreadRemaining && changed < batch.size && provider.hasUnreadIdentities(batch)) unreadRemaining = true
                    }
                    batch
                }
                if (rows.size < 100) break
                after = rows.last().id
            }
            MarkAllReadResult(mutations.count, unreadRemaining)
        }
    }

    suspend fun markInboxThreadsRead(threads: Set<Long>) = collectReadMutations { mutations ->
        markThreadsRead(threads, spam = false, mutations)
    }

    private suspend fun markThreadsRead(
        threads: Set<Long>, spam: Boolean, mutations: ReadMutations, tracked: Set<SmsKey> = emptySet(),
    ): Set<SmsKey> {
        access.requireSmsWrite()
        val changed = LinkedHashSet<SmsKey>()
        val through = provider.latestSmsId()
        for (threadsBatch in threads.chunked(100)) {
            var after = 0L
            while (after < through) {
                val batch = classificationLock.withTimedRoutingLock {
                    access.requireSmsWrite()
                    val rows = provider.unreadWindow(threadsBatch, null, after, 100, through, includeOutgoing = true, includeDate = true)
                    if (rows.isNotEmpty()) {
                        val archived = metadata.archivedIds(rows.map(UnreadSms::id)).toHashSet()
                        val scoped = rows.filter { (it.id in archived) == spam }
                        if (scoped.isNotEmpty()) {
                            val count = provider.markReadIdentities(scoped)
                            mutations.add(count, scoped.map(UnreadSms::id), scoped.map(UnreadSms::threadId))
                            if (tracked.isNotEmpty() && count == scoped.size) {
                                for (row in scoped) {
                                    val key = SmsKey(row.date ?: continue, row.id)
                                    if (key in tracked) changed.add(key)
                                }
                            }
                        }
                    }
                    rows
                }
                if (batch.size < 100) break
                after = batch.last().id
            }
        }
        return changed
    }

    suspend fun markInboxMessagesUnread(targets: List<UnreadSms>) = collectReadMutations(readValue = false) { mutations ->
        access.requireSmsWrite()
        for (batch in targets.chunked(100)) {
            classificationLock.withTimedRoutingLock {
                val archived = metadata.archivedIds(batch.map(UnreadSms::id)).toHashSet()
                for (target in batch) {
                    val thread = target.threadId ?: continue
                    if (target.id !in archived) {
                        mutations.add(provider.markUnread(thread, target.id, target.date), listOf(target.id), listOf(thread))
                    }
                }
            }
        }
    }

    private suspend inline fun <T> collectReadMutations(readValue: Boolean = true, write: (ReadMutations) -> T): T {
        val mutations = ReadMutations()
        try {
            return write(mutations)
        } finally {
            if (mutations.count > 0) {
                Perf.counter("sms.read_mutations", mutations.count)
                invalidateCounts(readOnly = true)
                val change = mutations.change(readValue)
                if (!appReadChanges.tryEmit(change)) withContext(NonCancellable) { appReadChanges.emit(change) }
            }
        }
    }

    private class ReadMutations {
        private var messages: MutableSet<Long>? = LinkedHashSet()
        private var threads: MutableSet<Long>? = LinkedHashSet()
        var count = 0
            private set

        fun add(changed: Int, candidates: List<Long>, threadIds: List<Long?>) {
            if (changed <= 0) return
            count += changed
            messages = if (changed == candidates.size) messages?.apply { addAll(candidates) }
                ?.takeIf { it.size <= MAX_SMS_CHANGE_IDS } else null
            threads = if (threadIds.any { it == null || it <= 0 }) null
                else threads?.apply { addAll(threadIds.filterNotNull()) }?.takeIf { it.size <= MAX_SMS_CHANGE_IDS }
        }

        fun change(readValue: Boolean): SmsChange =
            SmsChange(SmsChangeOrigin.App, SmsChangeType.ReadStatus, messages.orEmpty(), threads, readValue)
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

    data class InboxDay(val start: Long, val end: Long, val zone: String) {
        companion object {
            fun today(): InboxDay {
                val now = System.currentTimeMillis()
                val zone = android.icu.util.TimeZone.getDefault()
                fun midnight(offset: Int) = GregorianCalendar(zone).apply {
                    timeInMillis = now
                    setRepeatedWallTimeOption(Calendar.WALLTIME_FIRST)
                    setSkippedWallTimeOption(Calendar.WALLTIME_NEXT_VALID)
                    add(Calendar.DAY_OF_MONTH, offset)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
                return InboxDay(midnight(0), midnight(1), zone.id)
            }
        }
    }

    companion object {
        private val GLOBAL_NOTIFICATION_CHANGE = SmsChange(SmsChangeOrigin.App, SmsChangeType.Unknown)
        private const val COUNT_REFRESH_INTERVAL_MILLIS = 120L
        private const val ARCHIVE_REFRESH_INTERVAL_MILLIS = 750L
        private const val CONTACT_REVIEW_DELAY_MILLIS = 750L
        @Volatile private var instance: SmsServices? = null

        fun get(context: Context): SmsServices = instance ?: synchronized(this) {
            instance ?: SmsServices(context.applicationContext).also { instance = it }
        }
    }
}
