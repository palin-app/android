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
    private val archiveChanges = database.invalidationTracker.createFlow("archive", emitInitialState = false).map { Unit }
    val paging = SmsPagingRepository(provider, metadata, contacts, merge(providerChanges.drop(1), archiveChanges), background)
    val classification = ClassificationRepository(database, access, provider, classificationLock, background, providerChanges)
    val roleChanges = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    private val observeSms = MutableStateFlow(access.snapshot().let { it.held && it.read })

    init {
        background.launch {
            observeSms.flatMapLatest { if (it) merge(providerChanges, archiveChanges) else flowOf(Unit) }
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

    suspend fun archiveThreads(threads: Set<Long>) = classificationLock.withLock {
        val through = provider.latestSmsId()
        val now = System.currentTimeMillis()
        database.withTransaction {
            for (chunk in threads.chunked(100)) {
                var after = 0L
                do {
                    val positions = provider.threadPositions(chunk, after, through, 100)
                    if (positions.isEmpty()) break
                    metadata.archiveAll(positions.map { ArchivedMessage(it.smsId, now, it.smsDate) })
                    after = positions.last().smsId
                } while (positions.size == 100 && after < through)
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
