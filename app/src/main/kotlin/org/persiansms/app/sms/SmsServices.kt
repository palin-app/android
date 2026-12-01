package org.persiansms.app.sms

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.persiansms.app.data.sms.SmsMetadataDatabase
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.ArchivedPosition

@OptIn(ExperimentalCoroutinesApi::class)
internal class SmsServices private constructor(context: Context) {
    val access = SmsAccessManager(context)
    private val database = SmsMetadataDatabase.open(context)
    private val classificationLock = Mutex()
    val metadata = database.metadata()
    val provider = SmsProvider(context)
    val contacts = SmsContacts(context)
    val settings = SettingsRepository(context)
    val notifications = SmsNotifications(context, access, provider, metadata, contacts, settings)
    val transport = SmsTransport(context, access, provider, metadata, notifications, classificationLock)
    val mms = MmsInbox(context, access, metadata, notifications)
    val blockedNumbers = SmsBlockedNumbers(context)
    val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val providerChanges = provider.changes().shareIn(background, SharingStarted.WhileSubscribed(), replay = 1)
    private val archiveChanges = database.invalidationTracker.createFlow("archive", emitInitialState = false)
        .catch { if (it is CancellationException) throw it }
        .map { Unit }
    val messageChanges = merge(providerChanges, archiveChanges)
    val paging = SmsPagingRepository(
        provider, metadata, contacts, merge(providerChanges.drop(1), archiveChanges), background, classificationLock,
    )
    val classification = ClassificationRepository(database, access, provider, classificationLock, background, providerChanges)
    val roleChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val observeSms = MutableStateFlow(access.snapshot().let { it.held && it.read })

    init {
        background.launch {
            observeSms.flatMapLatest { if (it) messageChanges else flowOf(Unit) }
                .conflate().collect {
                try {
                    notifications.reconcile()
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
        }
    }

    fun updateNotificationAccess(state: SmsAccess = access.snapshot()) {
        observeSms.value = state.held && state.read
    }

    suspend fun threadReplyContext(threadId: Long): SmsReplyContext? = classificationLock.withLock {
        provider.threadReplyContext(threadId, metadata::archivedIds)
    }

    suspend fun singleThreadSim(threadId: Long): Int? =
        provider.singleThreadSim(threadId, metadata::archivedIds)

    suspend fun changeConversationSpam(threads: Set<Long>, spam: Boolean) = classificationLock.withLock {
        val now = System.currentTimeMillis()
        database.withTransaction {
            forEachThreadBatch(threads, inSpam = !spam) { positions ->
                if (spam) {
                    metadata.archiveAll(positions.map { ArchivedMessage(it.smsId, now, it.smsDate) })
                } else {
                    metadata.restore(positions.map(ArchivedPosition::smsId))
                }
            }
        }
        if (spam) notifications.reconcile()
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
                    metadata.archiveAll(rows.map { ArchivedMessage(it.id, now, it.date) })
                } else {
                    metadata.restore(rows.map(SmsMessageRow::id))
                }
            }
        }
        if (spam) notifications.reconcile()
    }

    suspend fun markRead(threadId: Long, ids: Set<Long>, spam: Boolean) = classificationLock.withLock {
        for (batch in ids.chunked(100)) {
            val archived = metadata.archivedIds(batch).toHashSet()
            provider.markRead(threadId, batch.filter { (it in archived) == spam }.toSet())
        }
    }

    suspend fun markInboxThreadsRead(threads: Set<Long>) = classificationLock.withLock {
        val through = provider.latestSmsId()
        for (threadsBatch in threads.chunked(100)) {
            var after = 0L
            while (after < through) {
                val batch = provider.unreadWindow(threadsBatch, null, after, 100, through, includeOutgoing = true)
                    .map(UnreadSms::id)
                if (batch.isEmpty()) break
                val archived = metadata.archivedIds(batch).toHashSet()
                provider.markRead(batch.filterNot(archived::contains))
                if (batch.size < 100) break
                after = batch.last()
            }
        }
    }

    suspend fun deleteInboxThreads(threads: Set<Long>) = classificationLock.withLock {
        forEachThreadBatch(threads, inSpam = false) { provider.deleteMessages(it.map(ArchivedPosition::smsId)) }
    }

    suspend fun deleteInboxMessages(threadId: Long, ids: Set<Long>) = classificationLock.withLock {
        for (batch in ids.chunked(100)) {
            val archived = metadata.archivedIds(batch).toHashSet()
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

    companion object {
        @Volatile private var instance: SmsServices? = null

        fun get(context: Context): SmsServices = instance ?: synchronized(this) {
            instance ?: SmsServices(context.applicationContext).also { instance = it }
        }
    }
}
