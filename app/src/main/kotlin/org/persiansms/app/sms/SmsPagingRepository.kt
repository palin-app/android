package org.persiansms.app.sms

import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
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
import org.persiansms.app.data.sms.ArchivedPosition
import org.persiansms.app.data.sms.SeekPagingSource
import org.persiansms.app.data.sms.SmsMetadataDao
import org.persiansms.app.data.sms.seekPages

@OptIn(FlowPreview::class)
internal class SmsPagingRepository(
    private val provider: SmsProvider,
    private val metadata: SmsMetadataDao,
    private val contacts: SmsContacts,
    private val changes: Flow<Unit>,
    private val background: CoroutineScope,
    private val classificationLock: Mutex,
) {
    private val historyChanges = changes.debounce(220)
    private var archiveIndex: Job? = null

    fun thread(
        id: Long,
        query: String,
        showContacts: Boolean,
        initialKey: SmsKey?,
        spam: Boolean,
        sendRefreshes: Flow<Unit>,
    ) =
        seekPages(merge(changes, sendRefreshes).debounce(220), initialKey) {
            val search = MessageSearch(query, showContacts)
            SeekPagingSource(keyOf = SmsMessageRow::key) { boundary, newer, inclusive, limit ->
                withContext(Dispatchers.IO) {
                    threadWindow(search, boundary, newer, inclusive, limit, id, spam)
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
    ) =
        seekPages(historyChanges) {
            val search = MessageSearch(query, showContacts, checkContactNames = true)
            val heads = LruCache<Long, SmsKey>(256)
            val unread = LruCache<Long, Int>(256)
            val windows = Mutex()
            val visiblePins = if (folderThreads == null) pinned else pinned.intersect(folderThreads)
            val allowedPins = if (excludedFolderThreads.isEmpty()) visiblePins else visiblePins - excludedFolderThreads
            var pinnedRows: List<SmsConversation>? = null
            SeekPagingSource<InboxKey, SmsConversation>(
                keyOf = { InboxKey(it.pinned, it.latest.key) },
            ) { boundary, towardStart, inclusive, limit ->
                withContext(Dispatchers.IO) {
                    windows.withLock {
                        if (folderThreads?.isEmpty() == true || towardStart && boundary == null) return@withLock emptyList()
                        val chronologicalAscending = towardStart != (filters.order == InboxOrder.Oldest)
                        val regularBoundary = boundary?.takeUnless(InboxKey::pinned)?.message
                        val regular = if (towardStart && regularBoundary != null && !filters.pinnedOnly) {
                            conversationWindow(
                                search, heads, unread, filters, allowedPins, spam,
                                regularBoundary, chronologicalAscending, false, limit, folderThreads, excludedFolderThreads,
                            )
                        } else {
                            emptyList()
                        }
                        if (regular.size == limit) return@withLock regular
                        val pins = if (towardStart || regularBoundary == null) {
                            val rows = pinnedRows ?: pinnedConversations(search, filters, allowedPins, spam).also { pinnedRows = it }
                            val pinBoundary = boundary?.takeIf(InboxKey::pinned)?.message
                            val ordered = if (chronologicalAscending) rows.asReversed() else rows
                            ordered.asSequence().filter {
                                if (pinBoundary == null) return@filter true
                                val position = compareValuesBy(it.latest.key, pinBoundary, SmsKey::date, SmsKey::id)
                                if (position == 0) inclusive else (position > 0) == chronologicalAscending
                            }.take(limit - regular.size).toList()
                        } else {
                            emptyList()
                        }
                        if (towardStart) return@withLock regular + pins
                        if (pins.size == limit || filters.pinnedOnly) return@withLock pins
                        pins + conversationWindow(
                            search, heads, unread, filters, allowedPins, spam,
                            regularBoundary, chronologicalAscending, inclusive, limit - pins.size, folderThreads, excludedFolderThreads,
                        )
                    }
                }
            }
        }

    fun spamMessages(query: String, showContacts: Boolean, filters: InboxFilters, pinned: Set<Long>) =
        seekPages(historyChanges) {
            val search = MessageSearch(query, showContacts, checkContactNames = true)
            SeekPagingSource(keyOf = { entry: SmsConversation -> entry.latest.key }) { boundary, towardStart, inclusive, limit ->
                withContext(Dispatchers.IO) {
                    val newer = towardStart != (filters.order == InboxOrder.Oldest)
                    var cursor = boundary
                    var include = inclusive
                    val results = ArrayList<SmsConversation>(limit)
                    while (results.size < limit) {
                        val (rows, messages) = spamBatch(cursor, newer, include, PROVIDER_BATCH, emptyList(), filters.sim)
                        val visible = messages.filter {
                            it.threadId > 0 && (!filters.pinnedOnly || it.threadId in pinned) &&
                                filters.read.matches(if (it.read) 0 else 1)
                        }
                        for (message in search.filter(visible)) {
                            results += SmsConversation(
                                message, if (message.read) 0 else 1, query, filters = filters, individual = true,
                            )
                            if (results.size == limit) break
                        }
                        if (rows.size < PROVIDER_BATCH) break
                        cursor = rows.last()
                        include = false
                    }
                    results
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
    ): List<SmsMessageRow> {
        var cursor = boundary
        var include = inclusive
        val result = ArrayList<SmsMessageRow>(limit)
        val windowSize = if (search.isEmpty) limit else PROVIDER_BATCH
        while (result.size < limit) {
            val (rows, scoped) = messageBatch(cursor, newer, include, windowSize, spam, threadIds = listOf(threadId))
            val visible = search.filter(scoped)
            result += visible.take(limit - result.size)
            if (rows.size < windowSize) break
            cursor = rows.last()
            include = false
        }
        return result
    }

    private suspend fun spamBatch(
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        excludedThreads: Collection<Long>,
        sim: Int?,
    ): Pair<List<SmsKey>, List<SmsMessageRow>> {
        val hasUndated = readArchive { metadata.undatedArchive(1).isNotEmpty() } ?: return emptyList<SmsKey>() to emptyList()
        if (hasUndated) {
            indexLegacyArchive()
            return messageBatch(boundary, newer, inclusive, limit, true, excludedThreads = excludedThreads, sim = sim)
        }
        return classificationLock.withLock {
            val positions = readArchive {
                if (newer) {
                    val cursor = boundary ?: SmsKey(Long.MIN_VALUE, Long.MIN_VALUE)
                    metadata.newerArchive(cursor.date, cursor.id, inclusive, limit)
                } else {
                    val cursor = boundary ?: SmsKey(Long.MAX_VALUE, Long.MAX_VALUE)
                    metadata.olderArchive(cursor.date, cursor.id, inclusive, limit)
                }
            }
            if (positions.isNullOrEmpty()) return@withLock emptyList<SmsKey>() to emptyList()
            val messages = provider.messagesByIds(positions.map(ArchivedPosition::smsId), sim)
            positions.map { it.key } to positions.mapNotNull { position ->
                messages[position.smsId]?.takeUnless { it.threadId in excludedThreads }
            }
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
    ): Pair<List<SmsKey>, List<SmsMessageRow>> = classificationLock.withLock {
        val rows = provider.messageWindow(boundary, newer, inclusive, limit, threadIds, excludedThreads, sim)
        rows.map(SmsMessageRow::key) to scopedMessages(rows, spam)
    }

    private suspend fun scopedMessages(rows: Collection<SmsMessageRow>, spam: Boolean): List<SmsMessageRow> {
        if (rows.isEmpty()) return emptyList()
        val archived = readArchive { metadata.archivedIds(rows.map(SmsMessageRow::id)).toHashSet() }.orEmpty()
        return rows.filter { (it.id in archived) == spam }
    }

    private inline fun <T> readArchive(read: () -> T): T? = try {
        read()
    } catch (error: Exception) {
        if (error is CancellationException) throw error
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
    ): List<SmsConversation> = buildList {
        for (batch in pinned.chunked(PROVIDER_BATCH)) {
            val heads = LruCache<Long, SmsKey>(PROVIDER_BATCH)
            resolveHeads(search, batch, heads, filters.sim, spam)
            val unread = LruCache<Long, Int>(PROVIDER_BATCH)
            val messages = classificationLock.withLock {
                scopedMessages(provider.messagesByIds(heads.snapshot().values.map(SmsKey::id), filters.sim).values, spam)
            }
            countUnread(messages.map(SmsMessageRow::threadId), unread, filters.sim, spam)
            for (row in messages) {
                val count = unread[row.threadId] ?: 0
                if (filters.read.matches(count)) add(SmsConversation(row, count, search.query, pinned = true, filters = filters))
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
    ): List<SmsConversation> {
        var cursor = boundary
        var include = inclusive
        val result = ArrayList<SmsConversation>(limit)
        val excluded = LinkedHashSet<Long>()
        val scanSize = if (search.isEmpty) PROVIDER_BATCH else INBOX_SEARCH_BATCH
        val excludedPins = pinned.takeIf { it.size <= 200 }.orEmpty()
        val providerThreads = folderThreads?.takeIf { it.size <= 200 }.orEmpty()
        val providerExclusions = excludedFolderThreads.takeIf { it.size <= 200 }.orEmpty()
        if (boundary != null) {
            heads.snapshot().forEach { (thread, head) ->
                val position = compareValuesBy(head, boundary, SmsKey::date, SmsKey::id)
                if (position == 0 && !inclusive || position != 0 && (position > 0) != newer) {
                    excluded += thread
                }
            }
        }
        while (result.size < limit) {
            val skip = excluded + excludedPins + providerExclusions
            val (rows, scoped) = if (spam) {
                spamBatch(cursor, newer, include, scanSize, skip, filters.sim)
            } else {
                messageBatch(
                    cursor, newer, include, scanSize, false, threadIds = providerThreads, excludedThreads = skip, sim = filters.sim,
                )
            }
            val candidates = search.filter(scoped.filter {
                it.threadId > 0 && it.threadId !in pinned && it.threadId !in excludedFolderThreads &&
                    folderThreads?.contains(it.threadId) != false
            })
            val threads = candidates.mapTo(LinkedHashSet(), SmsMessageRow::threadId)
            if (cursor == null && !newer) {
                for (row in candidates) {
                    if (heads[row.threadId] == null) heads.put(row.threadId, row.key)
                }
            } else {
                resolveHeads(search, threads.filter { heads[it] == null }, heads, filters.sim, spam)
            }
            val representatives = candidates.filter { heads[it.threadId] == it.key }
            if (newer) representatives.mapTo(excluded, SmsMessageRow::threadId) else excluded += threads
            while (excluded.size > 256) excluded.remove(excluded.first())
            val room = limit - result.size
            val requested = if (filters.read == InboxReadFilter.All) representatives.take(room) else representatives
            countUnread(requested.map(SmsMessageRow::threadId), unread, filters.sim, spam)
            for (row in requested) {
                val unreadCount = unread[row.threadId] ?: 0
                if (!filters.read.matches(unreadCount)) continue
                result += SmsConversation(row, unreadCount, search.query, filters = filters)
                if (result.size == limit) return result
            }
            if (rows.size < scanSize) break
            cursor = rows.last()
            include = false
        }
        return result
    }

    private suspend fun resolveHeads(
        search: MessageSearch,
        threads: List<Long>,
        heads: LruCache<Long, SmsKey>,
        sim: Int?,
        spam: Boolean,
    ) {
        val pending = threads.toMutableSet()
        var after: SmsKey? = null
        while (pending.isNotEmpty()) {
            val (rows, scoped) = messageBatch(after, false, false, PROVIDER_BATCH, spam, threadIds = pending, sim = sim)
            for (row in search.filter(scoped)) {
                if (pending.remove(row.threadId)) heads.put(row.threadId, row.key)
            }
            if (rows.size < PROVIDER_BATCH) return
            after = rows.last()
        }
    }

    private suspend fun countUnread(threads: List<Long>, cache: LruCache<Long, Int>, sim: Int?, spam: Boolean) {
        val pending = threads.distinct().filter { cache[it] == null }
        if (pending.isEmpty()) return
        var after = 0L
        val counts = HashMap<Long, Int>()
        while (true) {
            val rows = classificationLock.withLock {
                val batch = provider.unreadWindow(pending, sim, after, PROVIDER_BATCH, includeOutgoing = true)
                val archived = if (batch.isEmpty()) emptySet() else readArchive {
                    metadata.archivedIds(batch.map(UnreadSms::id)).toHashSet()
                }.orEmpty()
                for (row in batch) {
                    if ((row.id in archived) == spam) counts[row.threadId] = counts.getOrDefault(row.threadId, 0) + 1
                }
                batch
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
        private val phoneQuery = smsSearchNumber(query)
        private val nameParts = PersianSearch.normalize(query).split(' ').filter(String::isNotEmpty)
        private val joinedNameQuery = nameParts.joinToString("")
        private val contactMatches = LruCache<String, Boolean>(192)
        private val senderMatches = LruCache<String, Boolean>(256)
        private var contactNamesMatch: Boolean? = null
        val isEmpty: Boolean get() = search.isEmpty

        suspend fun filter(rows: List<SmsMessageRow>): List<SmsMessageRow> {
            if (search.isEmpty || rows.isEmpty()) return rows
            val matched = withContext(Dispatchers.Default) {
                rows.map { row ->
                    ensureActive()
                    matchesSender(row.address) || search.matches(row.body)
                }
            }
            if (matched.all { it }) return rows
            if (!showContacts) return rows.filterIndexed { index, _ -> matched[index] }
            if (checkContactNames && contactNamesMatch == null) {
                contactNamesMatch = contacts.hasNameMatch(::matchesContact) != false
            }
            return rows.filterIndexed { index, row ->
                matched[index] || contactNamesMatch != false && (contactMatches[row.address] ?: (
                    contacts.nameForSearch(row.address)?.let(::matchesContact) == true
                ).also { contactMatches.put(row.address, it) })
            }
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

    private val ArchivedPosition.key get() = SmsKey(smsDate, smsId)

    private companion object {
        const val PROVIDER_BATCH = 96
        const val INBOX_SEARCH_BATCH = 192
    }
}
