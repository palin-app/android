package org.persiansms.app.sms

import android.util.LruCache
import androidx.paging.PagingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.InboxOrder
import org.persiansms.app.data.InboxReadFilter
import org.persiansms.app.text.PersianSearch
import org.persiansms.app.data.sms.ArchiveListPosition
import org.persiansms.app.data.sms.ArchivedPosition
import org.persiansms.app.data.sms.SeekPagingSource
import org.persiansms.app.data.sms.SeekWindow
import org.persiansms.app.data.sms.SmsMetadataDao
import org.persiansms.app.data.sms.seekPages
import org.persiansms.app.data.sms.smsPagingConfig
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.Diagnostics

internal class SmsPagingRepository(
    private val provider: SmsProvider,
    private val metadata: SmsMetadataDao,
    private val contacts: SmsContacts,
    private val changes: Flow<SmsChange>,
    private val historyChanges: Flow<SmsChange>,
    private val background: CoroutineScope,
    private val classificationLock: Mutex,
) {
    private var archiveIndex: Job? = null

    fun thread(
        id: Long,
        query: String,
        showContacts: Boolean,
        initialKey: SmsKey?,
        spam: Boolean,
        sendRefreshes: Flow<SmsChange>,
        active: StateFlow<Boolean>,
    ) = PagingVisibility(active).let { visibility ->
        seekPages(
            visibility.changes(
                merge(changes.filter { it.affectsThread(id) && !(it.isAppReadStatus && it.readValue == true) }, sendRefreshes)
                    .coalesceSmsChanges(120),
            ),
            initialKey,
            config = THREAD_PAGING,
        ) {
            val search = MessageSearch(query, showContacts)
            SeekPagingSource(keyOf = SmsMessageRow::key, awaitReady = { visibility.await() }) { boundary, newer, inclusive, limit ->
                val rows = threadWindow(search, boundary, newer, inclusive, limit, id, spam, visibility)
                provider.rememberThreads(rows)
                SeekWindow(rows.map { row ->
                    currentCoroutineContext().ensureActive()
                    row.prepareBody(withLinks = true, query = query)
                })
            }
        }
    }

    fun conversations(
        query: String,
        showContacts: Boolean,
        filters: InboxFilters,
        pinned: Set<Long>,
        spam: Boolean,
        folderThreads: Set<Long>? = null,
        excludedFolderThreads: Set<Long> = emptySet(),
        active: StateFlow<Boolean>,
        contactsOnly: Boolean = false,
    ) = PagingVisibility(active).let { visibility ->
        seekPages(
            visibility.changes(historyChanges.filter { change ->
                change.threadIds?.any { thread ->
                    folderThreads?.contains(thread) != false && thread !in excludedFolderThreads &&
                        (!filters.pinnedOnly || thread in pinned)
                } != false
            }),
            config = if (query.isBlank()) smsPagingConfig else SEARCH_PAGING,
        ) {
            val search = MessageSearch(query, showContacts, checkContactNames = true)
            val heads = LruCache<Long, SmsKey>(256)
            val unread = LruCache<Long, Int>(256)
            val windows = Mutex()
            val contactScope = if (contactsOnly) ContactConversationScope() else null
            val visiblePins = if (folderThreads == null) pinned else pinned.intersect(folderThreads)
            val allowedPins = if (excludedFolderThreads.isEmpty()) visiblePins else visiblePins - excludedFolderThreads
            var pinnedRows: List<SmsConversation>? = null
            SeekPagingSource<InboxKey, SmsConversation>(
                keyOf = { InboxKey(it.pinned, it.latest.listKey) },
                awaitReady = { visibility.await() },
            ) { boundary, towardStart, inclusive, limit ->
                withContext(Dispatchers.IO) {
                    windows.withLock {
                        if (folderThreads?.isEmpty() == true || towardStart && boundary == null) {
                            return@withLock SeekWindow(emptyList())
                        }
                        if (spam) {
                            val scope = if (filters.pinnedOnly) allowedPins else folderThreads
                            if (scope?.isEmpty() == true) return@withLock SeekWindow(emptyList())
                            return@withLock conversationWindow(
                                search, heads, unread, filters, emptySet(), true,
                                boundary?.message, towardStart, inclusive, limit, scope, excludedFolderThreads, visibility,
                            )
                        }
                        val chronologicalAscending = towardStart != (filters.order == InboxOrder.Oldest)
                        val regularBoundary = boundary?.takeUnless(InboxKey::pinned)?.message
                        val regular: SeekWindow<SmsConversation> = if (towardStart && regularBoundary != null && !filters.pinnedOnly) {
                            conversationWindow(
                                search, heads, unread, filters, allowedPins, spam,
                                regularBoundary, chronologicalAscending, false, limit, folderThreads, excludedFolderThreads, visibility, contactScope,
                            )
                        } else {
                            SeekWindow(emptyList())
                        }
                        if (regular.rows.size == limit || regular.hasMore) return@withLock regular
                        val pins = if (towardStart || regularBoundary == null) {
                            val rows = pinnedRows ?: pinnedConversations(search, filters, allowedPins, spam, visibility, contactScope).also { pinnedRows = it }
                            val pinBoundary = boundary?.takeIf(InboxKey::pinned)?.message
                            val ordered = if (chronologicalAscending) rows.asReversed() else rows
                            ordered.asSequence().filter {
                                if (pinBoundary == null) return@filter true
                                val position = compareValuesBy(it.latest.key, pinBoundary, SmsKey::date, SmsKey::id)
                                if (position == 0) inclusive else (position > 0) == chronologicalAscending
                            }.take(limit - regular.rows.size).toList()
                        } else {
                            emptyList()
                        }
                        if (towardStart) return@withLock SeekWindow(regular.rows + pins)
                        if (pins.size == limit || filters.pinnedOnly) return@withLock SeekWindow(pins)
                        if (boundary == null && pins.isNotEmpty()) return@withLock SeekWindow(pins, hasMore = true)
                        val behind = conversationWindow(
                            search, heads, unread, filters, allowedPins, spam,
                            regularBoundary, chronologicalAscending, inclusive, limit - pins.size, folderThreads, excludedFolderThreads, visibility, contactScope,
                        )
                        SeekWindow(pins + behind.rows, behind.hasMore)
                    }
                }
            }
        }
    }

    fun spamMessages(query: String, showContacts: Boolean, filters: InboxFilters, pinned: Set<Long>, active: StateFlow<Boolean>) =
        PagingVisibility(active).let { visibility ->
            seekPages(visibility.changes(historyChanges.filter { !filters.pinnedOnly || it.threadIds?.any(pinned::contains) != false })) {
                val search = MessageSearch(query, showContacts, checkContactNames = true)
                SeekPagingSource(keyOf = { entry: SmsConversation -> entry.latest.listKey }, awaitReady = { visibility.await() }) { boundary, towardStart, inclusive, limit ->
                    withContext(Dispatchers.IO) {
                        var cursor = boundary
                        var include = inclusive
                        val results = ArrayList<SmsConversation>(limit)
                        visibility.await()
                        if (boundary == null && hasUndatedArchive() == true) indexLegacyArchive()
                        while (results.size < limit) {
                            visibility.await()
                            val (rows, messages) = spamBatch(cursor, towardStart, include, PROVIDER_BATCH, emptyList(), filters.sim)
                            val visible = messages.filter {
                                it.threadId > 0 && (!filters.pinnedOnly || it.threadId in pinned) &&
                                    filters.read.matches(if (it.read) 0 else 1)
                            }
                            for (message in search.filter(visible)) {
                                results += SmsConversation(
                                    message.prepareBody(withLinks = false), if (message.read) 0 else 1, query, filters = filters, individual = true,
                                )
                                if (results.size == limit) break
                            }
                            if (rows.size < PROVIDER_BATCH) break
                            if (results.isNotEmpty()) return@withContext SeekWindow(results, hasMore = true)
                            cursor = rows.last()
                            include = false
                        }
                        SeekWindow(results)
                    }
                }
            }
        }

    private suspend fun threadWindow(
        search: MessageSearch,
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        threadId: Long,
        spam: Boolean,
        visibility: PagingVisibility,
    ): List<SmsMessageRow> {
        var cursor = boundary
        var include = inclusive
        val result = ArrayList<SmsMessageRow>(limit)
        val threadIds = listOf(threadId)
        val windowSize = if (search.isEmpty) limit else PROVIDER_BATCH
        while (result.size < limit) {
            visibility.await()
            val rows = provider.messageWindow(cursor, newer, include, windowSize, threadIds = threadIds)
            val matches = search.filter(rows)
            if (matches.isNotEmpty()) {
                visibility.await()
                val scoped = scopedMessages(matches, spam)
                for (row in scoped) {
                    if (result.size == limit) break
                    result.add(row)
                }
            }
            if (rows.size < windowSize) break
            cursor = rows.last().key
            include = false
        }
        if (!spam) return result
        val retained = retainedThreadWindow(search, boundary, newer, inclusive, limit, threadId, visibility)
        val order = compareBy<SmsMessageRow> { it.date }.thenBy { it.id }
        return (result + retained).sortedWith(if (newer) order else order.reversed()).take(limit)
    }

    private suspend fun retainedThreadWindow(
        search: MessageSearch, boundary: SmsKey?, newer: Boolean, inclusive: Boolean,
        limit: Int, threadId: Long, visibility: PagingVisibility,
    ): List<SmsMessageRow> = buildList {
        var date = boundary?.date ?: if (newer) Long.MIN_VALUE else Long.MAX_VALUE
        var id = boundary?.id?.let { -it } ?: 0L
        var include = inclusive
        while (size < limit) {
            visibility.await()
            val page = if (newer) metadata.newerRetainedSpam(threadId, date, id, include, limit, null)
            else metadata.olderRetainedSpam(threadId, date, id, include, limit, null)
            addAll(search.filter(page.map { it.messageRow() }).take(limit - size))
            if (page.size < limit) break
            date = page.last().smsDate
            id = page.last().id
            include = false
        }
    }

    private suspend fun hasUndatedArchive(): Boolean? = readArchive {
        metadata.undatedArchive(1).isNotEmpty()
    }

    private suspend fun spamBatch(
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        excludedThreads: Collection<Long>,
        sim: Int?,
    ): Pair<List<SmsKey>, List<SmsMessageRow>> {
        val (positions, messages) = classificationLock.withLock {
            val positions = readArchive {
                if (newer) {
                    val cursor = boundary ?: SmsKey(Long.MIN_VALUE, Long.MIN_VALUE)
                    metadata.newerArchive(cursor.date, cursor.id, inclusive, limit)
                } else {
                    val cursor = boundary ?: SmsKey(Long.MAX_VALUE, Long.MAX_VALUE)
                    metadata.olderArchive(cursor.date, cursor.id, inclusive, limit)
                }
            }
            if (positions.isNullOrEmpty()) return emptyList<SmsKey>() to emptyList()
            val (retained, phone) = positions.map(ArchiveListPosition::smsId).partition { it < 0 }
            val local = metadata.retainedSpam(retained.map { -it }, sim).associate { -it.id to it.messageRow() }
            positions to (provider.messagesByIds(phone, sim) + local)
        }
        provider.rememberThreads(messages.values)
        return positions.map { it.key } to positions.mapNotNull { position ->
            messages[position.smsId]?.takeUnless { it.threadId in excludedThreads }?.copy(archivedAt = position.archivedAt)
        }
    }

    private suspend fun messageBatch(
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        spam: Boolean,
        threadIds: Collection<Long> = emptyList(),
        excludedThreads: Collection<Long> = emptyList(),
        sim: Int? = null,
    ): Pair<List<SmsKey>, List<SmsMessageRow>> {
        val (rows, archived) = classificationLock.withLock {
            val rows = provider.messageWindow(boundary, newer, inclusive, limit, threadIds, excludedThreads, sim)
            rows to archivedIds(rows.map(SmsMessageRow::id))
        }
        provider.rememberThreads(rows)
        return rows.map(SmsMessageRow::key) to rows.filter { (it.id in archived) == spam }
    }

    private suspend fun scopedMessages(rows: List<SmsMessageRow>, spam: Boolean): List<SmsMessageRow> {
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map(SmsMessageRow::id)
        val archived = classificationLock.withLock { archivedIds(ids) }
        provider.rememberThreads(rows)
        return rows.filter { (it.id in archived) == spam }
    }

    private suspend fun archivedIds(ids: List<Long>): Set<Long> {
        if (ids.isEmpty()) return emptySet()
        return readArchive {
            metadata.archivedIds(ids).toHashSet()
        }.orEmpty()
    }

    private inline fun <T> readArchive(read: () -> T): T? = try {
        read()
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        Diagnostics.record(DiagnosticKind.DATABASE_FAILED, DiagnosticComponent.DATABASE, error)
        null
    }

    @Synchronized
    private fun indexLegacyArchive() {
        if (archiveIndex?.isActive == true) return
        archiveIndex = background.launch {
            try {
                while (true) {
                    val rows = metadata.undatedArchive(PROVIDER_BATCH)
                    if (rows.isEmpty()) break
                    val dates = provider.datesByIds(rows.map { it.smsId })
                    metadata.updateArchiveDates(rows.map { ArchivedPosition(it.smsId, dates[it.smsId] ?: it.archivedAt) })
                    yield()
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
            }
        }
    }

    private suspend fun pinnedConversations(
        search: MessageSearch,
        filters: InboxFilters,
        pinned: Set<Long>,
        spam: Boolean,
        visibility: PagingVisibility,
        contactScope: ContactConversationScope?,
    ): List<SmsConversation> = buildList {
        for (batch in pinned.chunked(PROVIDER_BATCH)) {
            val heads = LruCache<Long, SmsKey>(PROVIDER_BATCH)
            val unread = LruCache<Long, Int>(PROVIDER_BATCH)
            val messages = ArrayList<SmsMessageRow>(batch.size)
            resolveHeads(search, batch, heads, filters.sim, spam, visibility) { messages.add(it) }
            val eligible = contactScope?.filter(messages) ?: messages
            countUnread(eligible.map(SmsMessageRow::threadId), unread, filters.sim, spam, visibility)
            for (row in eligible) {
                val count = unread[row.threadId] ?: 0
                if (filters.read.matches(count)) {
                    add(SmsConversation(
                        row, count, search.query, pinned = true, filters = filters,
                        previewText = if (search.isEmpty) null else normalizeSmsPreview(row.body),
                    ))
                }
            }
        }
    }.sortedWith(compareByDescending<SmsConversation> { it.latest.date }.thenByDescending { it.latest.id })

    private suspend fun conversationWindow(
        search: MessageSearch,
        heads: LruCache<Long, SmsKey>,
        unread: LruCache<Long, Int>,
        filters: InboxFilters,
        pinned: Set<Long>,
        spam: Boolean,
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        folderThreads: Set<Long>?,
        excludedFolderThreads: Set<Long>,
        visibility: PagingVisibility,
        contactScope: ContactConversationScope? = null,
    ): SeekWindow<SmsConversation> {
        val result = ArrayList<SmsConversation>(limit)
        val excluded = LinkedHashSet<Long>()
        val scanSize = if (search.isEmpty) PROVIDER_BATCH else INBOX_SEARCH_BATCH
        val excludedPins = pinned.takeIf { it.size <= 200 }.orEmpty()
        val providerThreads = folderThreads?.takeIf { it.size <= 200 }.orEmpty()
        val providerExclusions = excludedFolderThreads.takeIf { it.size <= 200 }.orEmpty()
        var resolveFromStart = !newer && boundary == null
        if (boundary != null) {
            heads.snapshot().forEach { (thread, head) ->
                val position = compareValuesBy(head, boundary, SmsKey::date, SmsKey::id)
                if (position == 0 && !inclusive || position != 0 && (position > 0) != newer) {
                    excluded += thread
                }
            }
        }
        fun eligible(thread: Long): Boolean =
            thread > 0 && thread !in pinned && thread !in excludedFolderThreads &&
                thread !in excluded && folderThreads?.contains(thread) != false

        suspend fun collectMatches(rows: List<SmsMessageRow>, closeOnPause: (() -> Unit)? = null) {
            val candidates = contactScope?.filter(rows) ?: rows
            if (candidates.isEmpty()) return
            val threads = candidates.mapTo(LinkedHashSet(), SmsMessageRow::threadId)
            if (resolveFromStart) {
                for (row in candidates) {
                    if (heads[row.threadId] == null) heads.put(row.threadId, row.listKey)
                }
                if (contactScope == null) resolveFromStart = false
            } else {
                resolveHeads(search, threads.filter { heads[it] == null }, heads, filters.sim, spam, visibility, closeOnPause)
            }
            val representatives = candidates.filter { heads[it.threadId] == it.listKey }
            if (newer) representatives.mapTo(excluded, SmsMessageRow::threadId) else excluded += threads
            while (excluded.size > 256) excluded.remove(excluded.first())
            val room = limit - result.size
            val requested = if (filters.read == InboxReadFilter.All) representatives.take(room) else representatives
            countUnread(requested.map(SmsMessageRow::threadId), unread, filters.sim, spam, visibility, closeOnPause)
            for (row in requested) {
                val unreadCount = unread[row.threadId] ?: 0
                if (!filters.read.matches(unreadCount)) continue
                result += SmsConversation(
                    row, unreadCount, search.query, filters = filters,
                    previewText = if (search.isEmpty) null else normalizeSmsPreview(row.body),
                )
                if (result.size == limit) break
            }
        }

        var partial = false
        if (!spam && (!search.isEmpty || contactScope != null)) {
            provider.visitMessageWindows(
                boundary, newer, inclusive, scanSize, providerThreads, excluded + excludedPins + providerExclusions, filters.sim,
                visibility = visibility, acceptsThread = ::eligible,
                matches = { address, body -> search.isEmpty || search.matches(address, body) },
            ) { matches, windowFull, closeOnPause ->
                val scoped = scopedMessages(matches, spam = false)
                collectMatches(scoped, closeOnPause)
                partial = result.isNotEmpty() && windowFull
                result.isEmpty()
            }
        } else {
            var cursor = boundary
            var include = inclusive
            visibility.await()
            if (spam && boundary == null && hasUndatedArchive() == true) indexLegacyArchive()
            while (result.size < limit) {
                visibility.await()
                val skip = excluded + excludedPins + providerExclusions
                val (rows, scoped) = if (spam) {
                    spamBatch(cursor, newer, include, scanSize, skip, filters.sim)
                } else {
                    messageBatch(
                        cursor, newer, include, scanSize, false, threadIds = providerThreads, excludedThreads = skip, sim = filters.sim,
                    )
                }
                collectMatches(search.filter(scoped.filter { eligible(it.threadId) }))
                if (rows.size < scanSize) break
                if (result.isNotEmpty()) {
                    partial = true
                    break
                }
                cursor = rows.last()
                include = false
            }
        }
        return SeekWindow(result, partial)
    }

    private inner class ContactConversationScope {
        private val exchanges = LruCache<Long, Boolean>(256)
        private var saved: Set<String>? = null

        suspend fun filter(rows: List<SmsMessageRow>): List<SmsMessageRow> {
            if (rows.isEmpty()) return rows
            val numbers = saved ?: contacts.savedNumbers().orEmpty().also { saved = it }
            val mobileRows = rows.filter { trainingMobileNumber(it.address) != null && !numbers.containsContact(it.address) }
            for (batch in mobileRows.map { it.threadId }.distinct().filter { exchanges[it] == null }.chunked(PROVIDER_BATCH)) {
                val confirmed = provider.threadsWithSmsExchange(batch.toSet())
                batch.forEach { exchanges.put(it, it in confirmed) }
            }
            return rows.filter {
                numbers.containsContact(it.address) || trainingMobileNumber(it.address) != null && exchanges[it.threadId] == true
            }
        }
    }

    private suspend fun resolveHeads(
        search: MessageSearch,
        threads: List<Long>,
        heads: LruCache<Long, SmsKey>,
        sim: Int?,
        spam: Boolean,
        visibility: PagingVisibility,
        closeOnPause: (() -> Unit)? = null,
        onResolved: ((SmsMessageRow) -> Unit)? = null,
    ) {
        if (threads.isEmpty()) return
        if (spam) {
            resolveArchiveHeads(search, threads, heads, sim, visibility)
            return
        }
        val pending = threads.toMutableSet()
        fun accept(row: SmsMessageRow) {
            if (pending.remove(row.threadId)) {
                heads.put(row.threadId, row.key)
                onResolved?.invoke(row)
            }
        }
        if (!search.isEmpty) {
            provider.visitMessageWindows(
                null, false, false, INBOX_SEARCH_BATCH, threads, emptyList(), sim,
                visibility = visibility, closeParentOnPause = closeOnPause, acceptsThread = pending::contains, matches = search::matches,
            ) { matches, _, _ ->
                val scoped = scopedMessages(matches, spam)
                scoped.forEach(::accept)
                pending.isNotEmpty()
            }
            return
        }
        var after: SmsKey? = null
        while (pending.isNotEmpty()) {
            visibility.await(closeOnPause)
            val (rows, scoped) = messageBatch(after, false, false, PROVIDER_BATCH, spam, threadIds = pending, sim = sim)
            scoped.forEach(::accept)
            if (rows.size < PROVIDER_BATCH) return
            after = rows.last()
        }
    }

    private suspend fun resolveArchiveHeads(
        search: MessageSearch,
        threads: List<Long>,
        heads: LruCache<Long, SmsKey>,
        sim: Int?,
        visibility: PagingVisibility,
    ) {
        var after: SmsKey? = null
        val latest = HashMap<Long, SmsKey>()
        while (true) {
            visibility.await()
            val (rows, positions) = classificationLock.withLock {
                val batch = provider.messageWindow(after, false, false, PROVIDER_BATCH, threadIds = threads, subscriptionId = sim)
                val archive = if (batch.isEmpty()) emptyList() else readArchive {
                    metadata.archiveListPositions(batch.map(SmsMessageRow::id))
                }.orEmpty()
                batch to archive.associateBy(ArchiveListPosition::smsId)
            }
            for (row in search.filter(rows.filter { it.id in positions })) {
                val key = positions.getValue(row.id).key
                val previous = latest[row.threadId]
                if (previous == null || compareValuesBy(key, previous, SmsKey::date, SmsKey::id) > 0) {
                    latest[row.threadId] = key
                }
            }
            if (rows.size < PROVIDER_BATCH) break
            after = rows.last().key
        }
        for (thread in threads) {
            var time = Long.MAX_VALUE
            var id = 0L
            while (true) {
                visibility.await()
                val retained = metadata.retainedSpamHeads(thread, time, id, PROVIDER_BATCH, sim)
                val match = search.filter(retained.map { it.messageRow() }).firstOrNull()
                if (match != null) {
                    val previous = latest[thread]
                    if (previous == null || compareValuesBy(match.listKey, previous, SmsKey::date, SmsKey::id) > 0) {
                        latest[thread] = match.listKey
                    }
                    break
                }
                if (retained.size < PROVIDER_BATCH) break
                time = retained.last().archivedAt
                id = retained.last().id
            }
        }
        latest.forEach { (thread, key) -> heads.put(thread, key) }
    }

    private suspend fun countUnread(
        threads: List<Long>,
        cache: LruCache<Long, Int>,
        sim: Int?,
        spam: Boolean,
        visibility: PagingVisibility,
        closeOnPause: (() -> Unit)? = null,
    ) {
        val pending = threads.distinct().filter { cache[it] == null }
        if (pending.isEmpty()) return
        var after = 0L
        val counts = HashMap<Long, Int>()
        while (true) {
            visibility.await(closeOnPause)
            val (rows, archived) = classificationLock.withLock {
                val batch = provider.unreadWindow(pending, sim, after, PROVIDER_BATCH, includeOutgoing = true)
                batch to archivedIds(batch.map(UnreadSms::id))
            }
            for (row in rows) {
                val thread = row.threadId ?: continue
                if ((row.id in archived) == spam) counts[thread] = counts.getOrDefault(thread, 0) + 1
            }
            if (rows.size < PROVIDER_BATCH) break
            after = rows.last().id
        }
        pending.forEach { cache.put(it, counts.getOrDefault(it, 0)) }
    }

    private inner class MessageSearch(
        val query: String,
        private val showContacts: Boolean,
        private val checkContactNames: Boolean = false,
    ) {
        private val search = PersianSearch(query)
        private val phoneQuery by lazy { smsSearchNumber(query) }
        private val nameParts by lazy { search.normalizedQuery.split(' ').filter(String::isNotEmpty) }
        private val joinedNameQuery by lazy { nameParts.joinToString("") }
        private val contactMatches = LruCache<String, Boolean>(192)
        private val senderMatches = LruCache<String, Boolean>(256)
        private var contactNumbers: Set<String>? = null
        private var contactNumbersLoaded = false
        val isEmpty: Boolean get() = search.isEmpty

        suspend fun filter(rows: List<SmsMessageRow>): List<SmsMessageRow> {
            if (search.isEmpty || rows.isEmpty()) return rows
            val caller = currentCoroutineContext()
            return rows.filter { row ->
                caller.ensureActive()
                matches(row.address, row.body)
            }
        }

        suspend fun matches(address: String, body: String): Boolean =
            matchesSender(address) || search.matches(body) || showContacts && matchesSavedName(address)

        private suspend fun matchesSavedName(address: String): Boolean {
            contactMatches[address]?.let { return it }
            val numberKey = contactNameSearchKey(address)
            if (numberKey != null && checkContactNames && !contactNumbersLoaded) {
                contactNumbers = contacts.matchingNumbers(::matchesContact)
                contactNumbersLoaded = true
            }
            val matches = numberKey != null && contactNumbers?.contains(numberKey) != false &&
                contacts.nameForSearch(address)?.let(::matchesContact) == true
            contactMatches.put(address, matches)
            return matches
        }

        private fun matchesSender(address: String): Boolean =
            senderMatches[address] ?: (
                search.matches(address) || phoneQuery?.let { smsSearchNumber(address)?.contains(it) } == true
            ).also { senderMatches.put(address, it) }

        private fun matchesContact(name: String): Boolean {
            if (search.matches(name)) return true
            val normalized = PersianSearch.normalize(name)
            return nameParts.all(normalized::contains) || normalized.replace(" ", "").contains(joinedNameQuery)
        }
    }

    private data class InboxKey(val pinned: Boolean, val message: SmsKey)

    private val ArchiveListPosition.key get() = SmsKey(archivedAt, smsId)

    private companion object {
        const val PROVIDER_BATCH = 96
        const val INBOX_SEARCH_BATCH = 192
        val THREAD_PAGING = PagingConfig(
            pageSize = smsPagingConfig.pageSize,
            prefetchDistance = smsPagingConfig.prefetchDistance,
            initialLoadSize = smsPagingConfig.pageSize,
            maxSize = smsPagingConfig.maxSize,
            enablePlaceholders = false,
        )
        val SEARCH_PAGING = PagingConfig(pageSize = 24, prefetchDistance = 4, initialLoadSize = 24, maxSize = 180, enablePlaceholders = false)
    }
}

private sealed interface PagingActivityChange {
    data class Activity(val active: Boolean) : PagingActivityChange
    data class Change(val change: SmsChange) : PagingActivityChange
}

internal class PagingVisibility(private val active: StateFlow<Boolean>) {
    private val ready = MutableStateFlow(false)

    fun changes(changes: Flow<SmsChange>): Flow<SmsChange> = flow {
        var visible = false
        var pending: SmsChange? = null
        val activity = active.map {
            if (!it) ready.value = false
            PagingActivityChange.Activity(it)
        }
        merge(activity, changes.map { PagingActivityChange.Change(it) }).collect { update ->
            when (update) {
                is PagingActivityChange.Activity -> visible = update.active
                is PagingActivityChange.Change -> pending = pending?.merge(update.change) ?: update.change
            }
            if (visible && active.value) {
                pending?.let { emit(it) }
                pending = null
                ready.value = true
            } else {
                ready.value = false
            }
        }
    }

    suspend fun await(closeOnPause: (() -> Unit)? = null) {
        if (active.value && ready.value) return
        closeOnPause?.invoke()
        val context = currentCoroutineContext()
        do {
            combine(active, ready) { visible, released -> visible && released }.first { it }
            context.ensureActive()
        } while (!active.value || !ready.value)
    }
}
