package org.persiansms.app.sms

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.persiansms.app.data.sms.SmsMetadataDao

internal data class MarkAllReadResult(val changed: Int, val unreadRemaining: Boolean)

internal class SmsReadRepository(
    private val provider: SmsProvider,
    private val access: SmsAccessManager,
    private val metadata: SmsMetadataDao,
    private val classificationLock: Mutex,
    private val appReadChanges: MutableSharedFlow<SmsChange>,
    private val invalidateReadCounts: () -> Unit,
) {
    suspend fun markRead(threadId: Long, keys: List<SmsKey>, spam: Boolean): SmsReadResult =
        collectReadMutations { mutations ->
            access.requireSmsWrite()
            val changed = LinkedHashSet<SmsKey>()
            val read = LinkedHashSet<SmsKey>()
            val unavailable = LinkedHashSet<SmsKey>()
            for (batch in keys.chunked(READ_BATCH_SIZE)) {
                classificationLock.withLock {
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
                    if (unread.isEmpty()) return@withLock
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
            for (batch in tracked.chunked(READ_BATCH_SIZE)) {
                classificationLock.withLock {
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
                val rows = classificationLock.withLock {
                    access.requireSmsWrite()
                    val batch = provider.unreadWindow(
                        null, null, after, READ_BATCH_SIZE, through, includeOutgoing = true, includeDate = true, includeUnassigned = true,
                    )
                    if (batch.isNotEmpty()) {
                        val changed = provider.markReadIdentities(batch)
                        mutations.add(changed, batch.map(UnreadSms::id), batch.map(UnreadSms::threadId))
                        if (!unreadRemaining && changed < batch.size && provider.hasUnreadIdentities(batch)) unreadRemaining = true
                    }
                    batch
                }
                if (rows.size < READ_BATCH_SIZE) break
                after = rows.last().id
            }
            MarkAllReadResult(mutations.count, unreadRemaining)
        }
    }

    suspend fun markInboxThreadsRead(threads: Set<Long>) = collectReadMutations { mutations ->
        markThreadsRead(threads, spam = false, mutations)
    }

    suspend fun markArchivedMessagesRead(scheduler: HistoryScanScheduler) = collectReadMutations { mutations ->
        var before = Long.MAX_VALUE
        while (true) {
            scheduler.yieldToIncoming()
            val next = classificationLock.withLock {
                access.requireSmsWrite()
                val batch = metadata.pendingArchiveReads(before, READ_BATCH_SIZE)
                if (batch.isEmpty()) return@withLock null
                val dates = batch.associate { it.smsId to it.smsDate }
                val unread = provider.unreadByIds(dates.keys.toList()).filter { it.date == dates[it.id] }
                val changed = if (unread.isEmpty()) 0 else provider.markReadIdentities(unread)
                mutations.add(changed, unread.map(UnreadSms::id), unread.map(UnreadSms::threadId))
                val remaining = if (changed == unread.size) emptySet() else {
                    provider.unreadByIds(unread.map(UnreadSms::id)).filter { it.date == dates[it.id] }.mapTo(HashSet(), UnreadSms::id)
                }
                val completed = dates.keys.filterNot { it in remaining }
                if (completed.isNotEmpty()) metadata.completeArchiveReads(completed)
                batch.last().smsId
            } ?: break
            before = next
        }
    }

    private suspend fun markThreadsRead(
        threads: Set<Long>, spam: Boolean, mutations: ReadMutations, tracked: Set<SmsKey> = emptySet(),
    ): Set<SmsKey> {
        access.requireSmsWrite()
        val changed = LinkedHashSet<SmsKey>()
        val through = provider.latestSmsId()
        for (threadsBatch in threads.chunked(READ_BATCH_SIZE)) {
            var after = 0L
            while (after < through) {
                val batch = classificationLock.withLock {
                    access.requireSmsWrite()
                    val rows = provider.unreadWindow(threadsBatch, null, after, READ_BATCH_SIZE, through, includeOutgoing = true, includeDate = true)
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
                if (batch.size < READ_BATCH_SIZE) break
                after = batch.last().id
            }
        }
        return changed
    }

    suspend fun markInboxMessagesUnread(targets: List<UnreadSms>) = collectReadMutations(readValue = false) { mutations ->
        access.requireSmsWrite()
        for (batch in targets.chunked(READ_BATCH_SIZE)) {
            classificationLock.withLock {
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
                invalidateReadCounts()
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
}

private const val READ_BATCH_SIZE = 100
