package org.persiansms.app.sms

import android.util.LruCache
import androidx.paging.PagingData
import androidx.paging.map
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.InboxOrder
import org.persiansms.app.data.InboxReadFilter
import org.persiansms.app.data.PersianSearch
import org.persiansms.app.data.sms.ArchivedPosition
import org.persiansms.app.data.sms.SeekPagingSource
import org.persiansms.app.data.sms.SmsMetadataDao
import org.persiansms.app.data.sms.seekPages

@OptIn(FlowPreview::class)
internal class SmsPagingRepository(
    private val provider: SmsProvider,
    private val metadata: SmsMetadataDao,
    private val contacts: SmsContacts,
    changes: Flow<Unit>,
    private val background: CoroutineScope,
) {
    private val changes = changes.debounce(220)
    private var archiveIndex: Job? = null

    fun thread(id: Long, query: String, showContacts: Boolean, initialKey: SmsKey?) =
        seekPages(changes, initialKey) {
            val search = MessageSearch(query, showContacts)
            SeekPagingSource(keyOf = SmsMessageRow::key) { boundary, newer, inclusive, limit ->
                withContext(Dispatchers.IO) {
                    messageWindow(search, boundary, newer, inclusive, limit, threadIds = listOf(id))
                }
            }
        }

    fun archive(query: String, showContacts: Boolean): Flow<PagingData<SmsMessageRow>> =
        seekPages<SmsKey, ArchiveRow>(changes) {
            val search = MessageSearch(query, showContacts)
            SeekPagingSource(keyOf = ArchiveRow::key) { boundary, newer, inclusive, limit ->
                withContext(Dispatchers.IO) { archiveWindow(search, boundary, newer, inclusive, limit) }
            }
        }.map { page -> page.map { row -> row.message } }

    fun inbox(
        query: String,
        showContacts: Boolean,
        filters: InboxFilters,
        pinned: Set<Long>,
        categoryThreads: Set<Long>?,
    ) =
        seekPages(changes) {
            val eligiblePins = if (categoryThreads == null) pinned else pinned intersect categoryThreads
            val search = MessageSearch(query, showContacts, checkContactNames = true)
            val heads = LruCache<Long, SmsKey>(256)
            val unread = LruCache<Long, Int>(256)
            val windows = Mutex()
            var pinnedRows: List<SmsConversation>? = null
            SeekPagingSource<InboxKey, SmsConversation>(
                keyOf = { InboxKey(it.pinned, it.latest.key) },
            ) { boundary, towardStart, inclusive, limit ->
                withContext(Dispatchers.IO) {
                    windows.withLock {
                        if (towardStart && boundary == null) return@withLock emptyList()
                        val chronologicalAscending = towardStart != (filters.order == InboxOrder.Oldest)
                        val regularBoundary = boundary?.takeUnless(InboxKey::pinned)?.message
                        val regular = if (towardStart && regularBoundary != null && !filters.pinnedOnly) {
                            conversationWindow(
                                search, heads, unread, filters, eligiblePins, categoryThreads,
                                regularBoundary, chronologicalAscending, false, limit,
                            )
                        } else {
                            emptyList()
                        }
                        if (regular.size == limit) return@withLock regular
                        val pins = if (towardStart || regularBoundary == null) {
                            val rows = pinnedRows ?: pinnedConversations(search, filters, eligiblePins).also { pinnedRows = it }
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
                            search, heads, unread, filters, eligiblePins, categoryThreads,
                            regularBoundary, chronologicalAscending, inclusive, limit - pins.size,
                        )
                    }
                }
            }
        }

    private suspend fun messageWindow(
        search: MessageSearch,
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
        threadIds: Collection<Long>,
    ): List<SmsMessageRow> {
        var cursor = boundary
        var include = inclusive
        val result = ArrayList<SmsMessageRow>(limit)
        val windowSize = if (search.isEmpty) limit else PROVIDER_BATCH
        while (result.size < limit) {
            val rows = provider.messageWindow(cursor, newer, include, windowSize, threadIds = threadIds)
            val visible = search.filter(withoutArchive(rows))
            result += visible.take(limit - result.size)
            if (rows.size < windowSize) break
            cursor = rows.last().key
            include = false
        }
        return result
    }

    private suspend fun archiveWindow(
        search: MessageSearch,
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
    ): List<ArchiveRow> {
        if (metadata.undatedArchive(1).isNotEmpty()) {
            indexLegacyArchive()
            return legacyArchiveWindow(search, boundary, newer, inclusive, limit)
        }
        var cursor = boundary ?: SmsKey(Long.MAX_VALUE, Long.MAX_VALUE)
        var include = inclusive
        val result = ArrayList<ArchiveRow>(limit)
        while (result.size < limit) {
            currentCoroutineContext().ensureActive()
            val positions = if (newer) {
                metadata.newerArchive(cursor.date, cursor.id, PROVIDER_BATCH)
            } else {
                metadata.olderArchive(cursor.date, cursor.id, include, PROVIDER_BATCH)
            }
            val messages = provider.messagesByIds(positions.map(ArchivedPosition::smsId))
            val matching = search.filter(messages.values.toList()).mapTo(HashSet()) { it.id }
            for (position in positions) {
                if (position.smsId in matching) {
                    result += ArchiveRow(position.key, messages.getValue(position.smsId))
                    if (result.size == limit) return result
                }
            }
            if (positions.size < PROVIDER_BATCH) break
            cursor = positions.last().key
            include = false
        }
        return result
    }

    private suspend fun legacyArchiveWindow(
        search: MessageSearch,
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
    ): List<ArchiveRow> {
        var cursor = boundary
        var include = inclusive
        val result = ArrayList<ArchiveRow>(limit)
        while (result.size < limit) {
            val rows = provider.messageWindow(cursor, newer, include, PROVIDER_BATCH)
            val archived = metadata.archivedIds(rows.map(SmsMessageRow::id)).toHashSet()
            val matching = search.filter(rows.filter { it.id in archived })
            for (row in matching) {
                result += ArchiveRow(row.key, row)
                if (result.size == limit) return result
            }
            if (rows.size < PROVIDER_BATCH) break
            cursor = rows.last().key
            include = false
        }
        return result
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
    ): List<SmsConversation> = buildList {
        for (batch in pinned.chunked(PROVIDER_BATCH)) {
            val heads = LruCache<Long, SmsKey>(PROVIDER_BATCH)
            resolveHeads(search, batch, heads, filters.sim)
            val unread = LruCache<Long, Int>(PROVIDER_BATCH)
            val messages = provider.messagesByIds(heads.snapshot().values.map(SmsKey::id)).values
            countUnread(messages.map(SmsMessageRow::threadId), unread, filters.sim)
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
        categoryThreads: Set<Long>?,
        boundary: SmsKey?,
        newer: Boolean,
        inclusive: Boolean,
        limit: Int,
    ): List<SmsConversation> {
        var cursor = boundary
        var include = inclusive
        val result = ArrayList<SmsConversation>(limit)
        val excluded = LinkedHashSet<Long>()
        val scanSize = if (search.isEmpty) PROVIDER_BATCH else INBOX_SEARCH_BATCH
        val excludedPins = pinned.takeIf { it.size <= 200 }.orEmpty()
        if (categoryThreads?.isEmpty() == true) return emptyList()
        val categoryInQuery = categoryThreads?.takeIf { it.size <= 200 }.orEmpty()
        if (boundary != null) {
            heads.snapshot().forEach { (thread, head) ->
                val position = compareValuesBy(head, boundary, SmsKey::date, SmsKey::id)
                if (position == 0 && !inclusive || position != 0 && (position > 0) != newer) {
                    excluded += thread
                }
            }
        }
        while (result.size < limit) {
            val rows = provider.messageWindow(
                cursor, newer, include, scanSize,
                threadIds = categoryInQuery, excludedThreads = excluded + excludedPins, subscriptionId = filters.sim,
            )
            val eligible = rows.filter { it.threadId > 0 && it.threadId !in pinned && (categoryThreads == null || it.threadId in categoryThreads) }
            val candidates = withoutArchive(search.filter(eligible))
            val threads = candidates.mapTo(LinkedHashSet(), SmsMessageRow::threadId)
            if (cursor == null && !newer) {
                for (row in candidates) {
                    if (heads[row.threadId] == null) heads.put(row.threadId, row.key)
                }
            } else {
                resolveHeads(search, threads.filter { heads[it] == null }, heads, filters.sim)
            }
            val representatives = candidates.filter { heads[it.threadId] == it.key }
            if (newer) representatives.mapTo(excluded, SmsMessageRow::threadId) else excluded += threads
            while (excluded.size > 256) excluded.remove(excluded.first())
            val room = limit - result.size
            val requested = if (filters.read == InboxReadFilter.All) representatives.take(room) else representatives
            countUnread(requested.map(SmsMessageRow::threadId), unread, filters.sim)
            for (row in requested) {
                val unreadCount = unread[row.threadId] ?: 0
                if (!filters.read.matches(unreadCount)) continue
                result += SmsConversation(row, unreadCount, search.query, filters = filters)
                if (result.size == limit) return result
            }
            if (rows.size < scanSize) break
            cursor = rows.last().key
            include = false
        }
        return result
    }

    private suspend fun resolveHeads(
        search: MessageSearch,
        threads: List<Long>,
        heads: LruCache<Long, SmsKey>,
        sim: Int?,
    ) {
        val pending = threads.toMutableSet()
        var after: SmsKey? = null
        while (pending.isNotEmpty()) {
            val rows = provider.messageWindow(after, false, false, PROVIDER_BATCH, threadIds = pending, subscriptionId = sim)
            for (row in withoutArchive(search.filter(rows))) {
                if (pending.remove(row.threadId)) heads.put(row.threadId, row.key)
            }
            if (rows.size < PROVIDER_BATCH) return
            after = rows.last().key
        }
    }

    private suspend fun countUnread(threads: List<Long>, cache: LruCache<Long, Int>, sim: Int?) {
        val pending = threads.distinct().filter { cache[it] == null }
        if (pending.isEmpty()) return
        var after = 0L
        val counts = HashMap<Long, Int>()
        while (true) {
            val rows = provider.unreadWindow(pending, sim, after, PROVIDER_BATCH, includeOutgoing = true)
            val archived = if (rows.isEmpty()) emptySet() else metadata.archivedIds(rows.map(UnreadSms::id)).toHashSet()
            for (row in rows) {
                if (row.id !in archived) counts[row.threadId] = counts.getOrDefault(row.threadId, 0) + 1
            }
            if (rows.size < PROVIDER_BATCH) break
            after = rows.last().id
        }
        pending.forEach { cache.put(it, counts.getOrDefault(it, 0)) }
    }

    private suspend fun withoutArchive(rows: List<SmsMessageRow>): List<SmsMessageRow> {
        if (rows.isEmpty()) return rows
        val archived = metadata.archivedIds(rows.map(SmsMessageRow::id)).toHashSet()
        return if (archived.isEmpty()) rows else rows.filterNot { it.id in archived }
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

    private data class ArchiveRow(val key: SmsKey, val message: SmsMessageRow)
    private val ArchivedPosition.key get() = SmsKey(smsDate, smsId)

    private companion object {
        const val PROVIDER_BATCH = 96
        const val INBOX_SEARCH_BATCH = 192
    }
}
