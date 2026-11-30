package org.persiansms.app.feature.sms

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.sms.SmsAccess
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsKey
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsRecipient
import org.persiansms.app.sms.SmsServices
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.SmsSimUnavailable
import org.persiansms.app.sms.declaresNoSmsReplies
import org.persiansms.app.sms.key
import org.persiansms.app.sms.smsDestination
import java.util.UUID

internal enum class SmsSurface { Inbox, Archive, Contacts, Other }
internal enum class SmsPermission { Messages, Contacts, Sim, Notifications }

internal sealed interface SmsRoute {
    data object Inbox : SmsRoute
    data object Media : SmsRoute
    data class Thread(val id: Long, val address: String, val searchMatch: SmsKey? = null) : SmsRoute
    data class Composer(val parent: Thread? = null) : SmsRoute
}

internal data class SmsDraft(
    val address: String = "",
    val body: String = "",
    val key: String = UUID.randomUUID().toString(),
)

internal data class SmsUiState(
    val access: SmsAccess = SmsAccess(),
    val sims: List<SmsSim> = emptyList(),
    val recipients: List<SmsRecipient>? = null,
    val recipientsFailed: Boolean = false,
    val recipientQuery: String = "",
    val media: List<MmsRecord> = emptyList(),
    val route: SmsRoute = SmsRoute.Inbox,
    val draft: SmsDraft = SmsDraft(),
    val query: String = "",
    val unreadOnly: Boolean = false,
    val inboxSim: Int? = null,
    val threadQuery: String = "",
    val threadReplyAllowed: Boolean? = null,
    val threadIncomingSubscriptionId: Int? = null,
    val threadBlocked: Boolean? = null,
    val threadBlockUpdating: Boolean = false,
    val threadMuted: Boolean? = null,
    val notificationsEnabled: Boolean = false,
    val threadContactRevision: Long = 0,
    val sentMessageId: Long? = null,
    val archiveQuery: String = "",
    val sending: Boolean = false,
    val sendSimOptions: List<SmsSim> = emptyList(),
    val notice: Int? = null,
    val openInbox: Long = 0,
)

internal sealed interface SmsAction {
    data object RequestRole : SmsAction
    data object RequestInitialAccess : SmsAction
    data object OpenPermissionSettings : SmsAction
    data object OpenNotificationSettings : SmsAction
    data object OpenNotificationChannel : SmsAction
    data object Write : SmsAction
    data class WriteTo(val number: String) : SmsAction
    data class PickRecipient(val uri: Uri) : SmsAction
    data object RecipientPickFailed : SmsAction
    data object Media : SmsAction
    data object Back : SmsAction
    data object Send : SmsAction
    data object Retry : SmsAction
    data class SendUsingSim(val id: Int) : SmsAction
    data object CancelSendSim : SmsAction
    data object DismissNotice : SmsAction
    data class RequestPermission(val permission: SmsPermission) : SmsAction
    data class SurfaceShown(val surface: SmsSurface) : SmsAction
    data class OpenThread(val row: SmsMessageRow, val fromSearch: Boolean = false) : SmsAction
    data object ShowThreadDetails : SmsAction
    data class DialThreadNumber(val number: String) : SmsAction
    data class OpenThreadContact(val number: String, val lookupUri: Uri?) : SmsAction
    data class SetThreadBlocked(val blocked: Boolean) : SmsAction
    data class SetThreadMuted(val muted: Boolean) : SmsAction
    data class Search(val query: String) : SmsAction
    data class SearchContacts(val query: String) : SmsAction
    data class EditAddress(val address: String) : SmsAction
    data class EditBody(val body: String) : SmsAction
    data class InboxFilter(val unreadOnly: Boolean, val sim: Int?) : SmsAction
    data class MessagesVisible(val threadId: Long, val rows: List<VisibleSms>) : SmsAction
    data class Archive(val id: Long, val date: Long, val archived: Boolean) : SmsAction
    data class DownloadMms(val key: String) : SmsAction
    data class ExportMms(val key: String, val target: Uri) : SmsAction
}

internal data class VisibleSms(val id: Long, val unread: Boolean)

internal class SmsViewModel(private val services: SmsServices) : ViewModel() {
    private val mutableState = MutableStateFlow(SmsUiState())
    val state = mutableState.asStateFlow()
    val contacts = services.contacts
    private var surface = SmsSurface.Other
    private var foreground = false
    private var pendingRecovery: Job? = null
    private var contactLoad: Job? = null
    private var simLoad: Job? = null
    private var blockStatusLoad: Job? = null

    val conversations: Flow<PagingData<SmsConversation>> = pages(
        options = { InboxOptions(it.query, it.access.contacts, it.inboxSim, it.unreadOnly) },
        query = InboxOptions::query,
        clearPendingResults = true,
    ) { services.paging.inbox(it.query, it.contacts, it.sim, it.unreadOnly) }

    val archive: Flow<PagingData<SmsMessageRow>> = pages(
        options = { Pair(it.archiveQuery, it.access.contacts) },
        query = { it.first },
    ) { services.paging.archive(it.first, it.second) }

    val messages: Flow<PagingData<SmsMessageRow>> = pages(
        options = { state ->
            val thread = when (val route = state.route) {
                is SmsRoute.Thread -> route
                is SmsRoute.Composer -> route.parent
                else -> null
            }
            thread?.let {
                ThreadOptions(
                    it.id, state.threadQuery, state.access.contacts, state.sentMessageId,
                    it.searchMatch.takeIf { _ -> state.threadQuery.isBlank() },
                )
            }
        },
        query = ThreadOptions::query,
    ) { services.paging.thread(it.id, it.query, it.contacts, it.initialKey) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <O : Any, T : Any> pages(
        options: (SmsUiState) -> O?,
        query: (O) -> String,
        clearPendingResults: Boolean = false,
        load: (O) -> Flow<PagingData<T>>,
    ): Flow<PagingData<T>> = state.map { if (it.access.read) options(it) else null }
        .distinctUntilChanged()
        .flatMapLatest { settings ->
            flow {
                if (settings == null) {
                    emit(PagingData.empty<T>())
                } else {
                    if (clearPendingResults) {
                        val idle = LoadState.NotLoading(endOfPaginationReached = false)
                        emit(PagingData.empty<T>(LoadStates(LoadState.Loading, idle, idle)))
                    }
                    if (query(settings).isNotBlank()) delay(if (clearPendingResults) 160 else 250)
                    emitAll(load(settings))
                }
            }
        }.cachedIn(viewModelScope)

    init {
        viewModelScope.launch { services.roleChanges.collectLatest { refreshAccess() } }
        watchThreadReplies()
        viewModelScope.launch {
            services.metadata.observeMms()
                .catch { if (it is CancellationException) throw it else alert(R.string.sms_read_error) }
                .collectLatest { media -> mutableState.update { it.copy(media = media) } }
        }
    }

    fun roleRequest(): Intent? = services.access.roleRequest()

    fun permissions(vararg groups: SmsPermission): Array<String> {
        val access = services.access.snapshot()
        return groups.flatMap { group ->
            when (group) {
                SmsPermission.Messages -> if (access.roleReady && access.held) {
                    access.missingSmsPermissions().asList()
                } else {
                    emptyList()
                }
                SmsPermission.Contacts -> if (!access.contacts) listOf(Manifest.permission.READ_CONTACTS) else emptyList()
                SmsPermission.Sim -> if (access.available && !access.sims) {
                    listOf(Manifest.permission.READ_PHONE_STATE)
                } else {
                    emptyList()
                }
                SmsPermission.Notifications -> if (Build.VERSION.SDK_INT >= 33 && !access.notifications) {
                    listOf(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    emptyList()
                }
            }
        }.toTypedArray()
    }

    fun setForeground(active: Boolean) {
        foreground = active
        if (active) {
            contacts.invalidate()
            mutableState.update {
                if (it.route is SmsRoute.Thread) it.copy(threadContactRevision = it.threadContactRevision + 1) else it
            }
            refreshAccess()
        } else {
            contactLoad?.cancel()
        }
    }

    fun refreshAccess() {
        val old = mutableState.value.access
        val access = services.access.snapshot()
        services.updateNotificationAccess(access)
        if (old.contacts && !access.contacts) contacts.invalidate()
        mutableState.update { current ->
            current.copy(
                access = access,
                notificationsEnabled = services.notifications.enabled(),
                threadReplyAllowed = current.threadReplyAllowed.takeIf { access.read },
                threadIncomingSubscriptionId = current.threadIncomingSubscriptionId.takeIf { access.read },
                threadBlocked = current.threadBlocked.takeIf { access.held },
                sendSimOptions = if (access.canSend && access.sims) current.sendSimOptions else emptyList(),
                recipients = if (access.contacts) current.recipients else null,
            )
        }
        if (old.held && !access.held) alert(R.string.sms_role_lost)
        simLoad?.cancel()
        simLoad = viewModelScope.launch {
            val sims = withContext(Dispatchers.IO) {
                try {
                    services.access.activeSims()
                } catch (_: SecurityException) {
                    emptyList()
                } catch (_: UnsupportedOperationException) {
                    emptyList()
                }
            }
            mutableState.update { current ->
                val available = if (current.access.sims) sims else emptyList()
                current.copy(sims = available, inboxSim = current.inboxSim?.takeIf { id -> available.any { it.id == id } })
            }
        }
        if (pendingRecovery?.isActive != true) {
            pendingRecovery = viewModelScope.launch {
                try {
                    val mmsStored = services.mms.replayNotices()
                    val smsStored = !access.held || services.transport.replayPending()
                    withContext(Dispatchers.IO) { services.notifications.reconcile() }
                    if (!smsStored || !mmsStored) alert(R.string.sms_storage_error)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(R.string.sms_storage_error)
                }
            }
        }
        if (surface == SmsSurface.Contacts) refreshRecipients()
        if (state.value.threadBlocked != null) refreshThreadBlock()
    }

    fun openIntent(intent: Intent) {
        val uri = intent.data ?: return
        when {
            intent.action == Intent.ACTION_VIEW && uri.scheme == "persiansms" && uri.authority == "message" -> {
                val parts = uri.pathSegments
                when (parts.firstOrNull()) {
                    "thread" -> parts.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0 }?.let { id ->
                        show(SmsRoute.Thread(id, ""), SmsDraft(), external = true)
                    }
                    "media" -> {
                        parts.getOrNull(1)?.takeIf { it.matches(MMS_KEY) }?.let(services.notifications::dismissMms)
                        show(SmsRoute.Media, SmsDraft(), external = true)
                    }
                    "inbox" -> show(SmsRoute.Inbox, SmsDraft(), external = true)
                }
            }
            intent.action == Intent.ACTION_SENDTO &&
                uri.scheme in setOf("sms", "smsto", "mms", "mmsto") -> {
                val address = Uri.decode(uri.encodedSchemeSpecificPart.orEmpty().substringBefore('?'))
                val body = intent.getCharSequenceExtra("sms_body")?.toString()
                    ?: intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
                show(SmsRoute.Composer(), SmsDraft(address = address, body = body), external = true)
                if (intent.hasExtra(Intent.EXTRA_STREAM)) alert(R.string.sms_attachment_unsupported)
            }
        }
    }

    fun onAction(action: SmsAction) {
        when (action) {
            SmsAction.Write -> if (mutableState.value.access.canSend) show(SmsRoute.Composer(), SmsDraft())
            is SmsAction.WriteTo -> if (mutableState.value.access.canSend) {
                show(SmsRoute.Composer(), SmsDraft(address = action.number), external = true)
            }
            is SmsAction.PickRecipient -> {
                val draftKey = state.value.draft.key
                viewModelScope.launch {
                    val number = contacts.pickedNumber(action.uri)
                    if (state.value.draft.key == draftKey) {
                        if (number != null) edit { it.copy(address = number) } else alert(R.string.sms_contact_pick_failed)
                    }
                }
            }
            SmsAction.RecipientPickFailed -> alert(R.string.sms_contact_pick_failed)
            SmsAction.Media -> show(SmsRoute.Media, SmsDraft())
            SmsAction.Back -> {
                val current = mutableState.value
                if (!current.sending) {
                    val parent = (current.route as? SmsRoute.Composer)?.parent
                    show(parent ?: SmsRoute.Inbox, SmsDraft(address = parent?.address.orEmpty()))
                }
            }
            SmsAction.Send -> send()
            is SmsAction.SendUsingSim -> send(action.id)
            SmsAction.CancelSendSim -> mutableState.update { it.copy(sendSimOptions = emptyList()) }
            SmsAction.Retry -> refreshAccess()
            SmsAction.DismissNotice -> mutableState.update { it.copy(notice = null) }
            is SmsAction.SurfaceShown -> {
                if (surface != action.surface) {
                    surface = action.surface
                    if (surface == SmsSurface.Contacts) refreshRecipients()
                }
            }
            is SmsAction.OpenThread -> show(
                SmsRoute.Thread(action.row.threadId, action.row.address, action.row.key.takeIf { action.fromSearch }),
                SmsDraft(address = action.row.address),
            )
            SmsAction.ShowThreadDetails -> refreshThreadBlock()
            is SmsAction.SetThreadBlocked -> setThreadBlocked(action.blocked)
            is SmsAction.SetThreadMuted -> setThreadMuted(action.muted)
            is SmsAction.Search -> {
                mutableState.update {
                    when {
                        surface == SmsSurface.Archive -> it.copy(archiveQuery = action.query)
                        it.route is SmsRoute.Thread -> it.copy(threadQuery = action.query)
                        else -> it.copy(query = action.query)
                    }
                }
            }
            is SmsAction.SearchContacts -> mutableState.update { it.copy(recipientQuery = action.query) }
            is SmsAction.EditAddress -> edit { it.copy(address = action.address) }
            is SmsAction.EditBody -> edit { it.copy(body = action.body) }
            is SmsAction.InboxFilter -> {
                val current = state.value
                if (current.unreadOnly == action.unreadOnly && current.inboxSim == action.sim) return
                mutableState.update {
                    it.copy(unreadOnly = action.unreadOnly, inboxSim = action.sim)
                }
            }
            is SmsAction.MessagesVisible -> markVisible(action)
            is SmsAction.Archive -> changeArchive(action)
            is SmsAction.DownloadMms -> viewModelScope.launch {
                try {
                    if (!services.mms.download(action.key)) alert(R.string.mms_download_error)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(if (error is SmsSimUnavailable) R.string.sms_sim_required else R.string.mms_download_error)
                }
            }
            is SmsAction.ExportMms -> viewModelScope.launch {
                try {
                    if (!services.mms.export(action.key, action.target)) alert(R.string.mms_export_error)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(R.string.mms_export_error)
                }
            }
            SmsAction.RequestRole, SmsAction.RequestInitialAccess,
            SmsAction.OpenPermissionSettings, SmsAction.OpenNotificationSettings, SmsAction.OpenNotificationChannel, is SmsAction.RequestPermission,
            is SmsAction.DialThreadNumber, is SmsAction.OpenThreadContact -> Unit
        }
    }

    fun alert(message: Int) {
        mutableState.update { it.copy(notice = message) }
    }

    private fun refreshRecipients() {
        contactLoad?.cancel()
        if (!state.value.access.contacts) return
        mutableState.update { it.copy(recipientsFailed = false) }
        contactLoad = viewModelScope.launch {
            val recipients = contacts.recipients()
            mutableState.update {
                if (it.access.contacts) it.copy(recipients = recipients, recipientsFailed = recipients == null) else it
            }
        }
    }

    private fun show(route: SmsRoute, draft: SmsDraft, external: Boolean = false, sentMessageId: Long? = null) {
        mutableState.update {
            val previousThread = (it.route as? SmsRoute.Thread) ?: (it.route as? SmsRoute.Composer)?.parent
            val nextThread = (route as? SmsRoute.Thread) ?: (route as? SmsRoute.Composer)?.parent
            val sameThread = nextThread != null && nextThread == previousThread
            it.copy(
                route = route, draft = draft, sendSimOptions = emptyList(),
                threadBlocked = it.threadBlocked.takeIf { sameThread },
                threadBlockUpdating = sameThread && it.threadBlockUpdating,
                threadMuted = it.threadMuted.takeIf { nextThread != null && nextThread.id == previousThread?.id },
                threadIncomingSubscriptionId = it.threadIncomingSubscriptionId.takeIf {
                    nextThread != null && nextThread.id == previousThread?.id
                },
                threadQuery = if (sentMessageId == null && nextThread?.id == previousThread?.id) it.threadQuery else "",
                threadReplyAllowed = it.threadReplyAllowed.takeIf { _ ->
                    nextThread != null && nextThread.id == previousThread?.id && nextThread.address.isNotBlank()
                },
                sentMessageId = sentMessageId ?: it.sentMessageId.takeIf { _ -> nextThread?.id == previousThread?.id },
                openInbox = if (external) System.nanoTime() else it.openInbox,
            )
        }
    }

    private fun edit(update: (SmsDraft) -> SmsDraft) {
        mutableState.update { if (it.sending) it else it.copy(draft = update(it.draft)) }
    }

    private fun setThreadMuted(muted: Boolean) {
        val thread = state.value.route as? SmsRoute.Thread ?: return
        viewModelScope.launch {
            try {
                services.settings.setThreadMuted(thread.id, muted)
                mutableState.update {
                    if ((it.route as? SmsRoute.Thread)?.id == thread.id) it.copy(threadMuted = muted) else it
                }
                withContext(Dispatchers.IO) { services.notifications.reconcile() }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.settings_write_error)
            }
        }
    }

    private fun refreshThreadBlock() {
        val current = state.value
        if (!current.access.held || current.threadBlockUpdating) return
        val thread = current.route as? SmsRoute.Thread ?: return
        val number = smsDestination(thread.address) ?: return
        blockStatusLoad?.cancel()
        blockStatusLoad = viewModelScope.launch {
            val blocked = try {
                services.blockedNumbers.status(number)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
            mutableState.update {
                if (it.route == thread && it.access.held) it.copy(threadBlocked = blocked) else it
            }
        }
    }

    private fun setThreadBlocked(blocked: Boolean) {
        val current = state.value
        if (!current.access.held || current.threadBlockUpdating || current.threadBlocked != !blocked) return
        val thread = current.route as? SmsRoute.Thread ?: return
        val number = smsDestination(thread.address) ?: return
        blockStatusLoad?.cancel()
        mutableState.update { it.copy(threadBlockUpdating = true) }
        viewModelScope.launch {
            try {
                val result = services.blockedNumbers.setBlocked(number, blocked)
                check(result == blocked)
                mutableState.update {
                    if (it.route == thread && it.access.held) it.copy(threadBlocked = result) else it
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if (state.value.route == thread) {
                    alert(R.string.sms_thread_action_error)
                    mutableState.update { it.copy(threadBlockUpdating = false) }
                    refreshThreadBlock()
                }
            } finally {
                mutableState.update {
                    if (it.route == thread) it.copy(threadBlockUpdating = false) else it
                }
            }
        }
    }

    private fun send(selectedSim: Int? = null) {
        val snapshot = mutableState.value
        if (!snapshot.access.canSend || !snapshot.access.sims || snapshot.sending || snapshot.draft.body.isBlank()) return
        if (snapshot.route is SmsRoute.Thread && snapshot.threadReplyAllowed != true) return
        if (selectedSim != null && snapshot.sendSimOptions.none { it.id == selectedSim }) return
        if (selectedSim == null && snapshot.sendSimOptions.isNotEmpty()) return
        val draft = snapshot.draft
        mutableState.update { it.copy(sending = true, sendSimOptions = emptyList()) }
        viewModelScope.launch {
            try {
                val sims = withContext(Dispatchers.IO) { services.access.activeSims() }
                if (sims.isEmpty()) throw SmsSimUnavailable()
                val sim = when {
                    selectedSim != null -> sims.firstOrNull { it.id == selectedSim } ?: throw SmsSimUnavailable()
                    sims.size == 1 -> sims.single()
                    else -> withContext(Dispatchers.IO) {
                        val thread = when (val route = snapshot.route) {
                            is SmsRoute.Thread -> route
                            is SmsRoute.Composer -> route.parent
                            else -> null
                        }
                        val preferred = thread?.let { services.provider.singleThreadSim(it.id) }
                        sims.firstOrNull { it.id == preferred }
                    }
                }
                val current = state.value
                if (current.draft.key != draft.key || current.route is SmsRoute.Thread && current.threadReplyAllowed != true) return@launch
                if (sim == null) {
                    mutableState.update { it.copy(sendSimOptions = sims) }
                    return@launch
                }
                val message = services.transport.send(draft.address, draft.body, sim.id, draft.key)
                if (mutableState.value.draft.key == draft.key) {
                    show(SmsRoute.Thread(message.threadId, message.address), SmsDraft(address = message.address), sentMessageId = message.id)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(
                    when (error) {
                        is SmsSimUnavailable -> R.string.sms_sim_required
                        is IllegalArgumentException -> R.string.sms_invalid_message
                        else -> R.string.sms_send_error
                    },
                )
            } finally {
                mutableState.update { it.copy(sending = false) }
            }
        }
    }

    private fun changeArchive(action: SmsAction.Archive) = viewModelScope.launch {
        try {
            if (action.archived) {
                services.metadata.archive(ArchivedMessage(action.id, System.currentTimeMillis(), action.date))
            } else {
                services.metadata.restore(action.id)
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            alert(R.string.sms_archive_error)
        }
    }

    private fun watchThreadReplies() = viewModelScope.launch {
        state.map { snapshot ->
            val thread = snapshot.route as? SmsRoute.Thread
            thread?.id?.takeIf { snapshot.access.read }?.let { it to snapshot.draft.key }
        }.distinctUntilChanged().collectLatest { openThread ->
            if (openThread != null) {
                try {
                    val muted = services.settings.isThreadMuted(openThread.first)
                    mutableState.update {
                        if ((it.route as? SmsRoute.Thread)?.id == openThread.first) it.copy(threadMuted = muted) else it
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(R.string.settings_read_error)
                }
                services.providerChanges.conflate().collect {
                    updateThreadReply(openThread.first, openThread.second)
                }
            }
        }
    }

    private suspend fun updateThreadReply(threadId: Long, draftKey: String) {
        val thread = state.value.route as? SmsRoute.Thread ?: return
        if (thread.id != threadId) return
        try {
            val context = withContext(Dispatchers.IO) { services.provider.threadReplyContext(threadId) }
            val address = thread.address.ifBlank {
                context?.address.orEmpty().ifBlank {
                    withContext(Dispatchers.IO) { services.provider.threadAddress(threadId) }.orEmpty()
                }
            }
            val allowed = smsDestination(address) != null && withContext(Dispatchers.Default) {
                context?.incomingBody?.let(::declaresNoSmsReplies) != true
            }
            mutableState.update { current ->
                val route = current.route as? SmsRoute.Thread
                if (route?.id != threadId || current.draft.key != draftKey || !current.access.read) {
                    current
                } else {
                    current.copy(
                        route = route.copy(address = address),
                        draft = current.draft.copy(address = address),
                        threadReplyAllowed = allowed,
                        threadIncomingSubscriptionId = context?.incomingSubscriptionId,
                        sendSimOptions = if (allowed) current.sendSimOptions else emptyList(),
                    )
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (thread.address.isBlank()) alert(R.string.sms_read_error)
            mutableState.update { current ->
                if (current.draft.key == draftKey && current.access.read && current.threadReplyAllowed == null) {
                    current.copy(threadReplyAllowed = smsDestination(thread.address) != null)
                } else current
            }
        }
    }

    private fun markVisible(action: SmsAction.MessagesVisible) {
        val snapshot = state.value
        if (!foreground || !snapshot.access.read || (snapshot.route as? SmsRoute.Thread)?.id != action.threadId) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (snapshot.access.held) {
                    val unread = action.rows.filter(VisibleSms::unread).mapTo(HashSet(), VisibleSms::id)
                    services.provider.markRead(action.threadId, unread)
                    services.notifications.reconcile()
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.sms_read_error)
            }
        }
    }

    private data class InboxOptions(val query: String, val contacts: Boolean, val sim: Int?, val unreadOnly: Boolean)
    private data class ThreadOptions(
        val id: Long,
        val query: String,
        val contacts: Boolean,
        val sentMessageId: Long?,
        val initialKey: SmsKey?,
    )


    private companion object {
        val MMS_KEY = Regex("[a-f0-9]{64}")
    }
}
