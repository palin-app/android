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
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.InboxPreferences
import org.persiansms.app.data.PersianSearch
import org.persiansms.app.data.ThreadAppearance
import org.persiansms.app.data.ThreadPreferences
import org.persiansms.app.data.messageTextScaleRange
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
    val simsLoaded: Boolean = false,
    val inboxPreferences: InboxPreferences? = null,
    val inboxSelection: Map<Long, InboxTarget> = emptyMap(),
    val inboxDelete: List<InboxTarget> = emptyList(),
    val inboxActionRunning: Boolean = false,
    val inboxBlocked: Pair<Long, Boolean>? = null,
    val threadQuery: String = "",
    val threadReplyAllowed: Boolean? = null,
    val threadIncomingSubscriptionId: Int? = null,
    val threadBlocked: Boolean? = null,
    val threadBlockUpdating: Boolean = false,
    val threadMuted: Boolean? = null,
    val threadPreferences: ThreadPreferences = ThreadPreferences(),
    val threadDeleteMode: Boolean = false,
    val threadDeleteIds: Set<Long> = emptySet(),
    val threadDeleteConfirm: Boolean = false,
    val deletingMessages: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val threadContactRevision: Long = 0,
    val sentMessageId: Long? = null,
    val archiveQuery: String = "",
    val sending: Boolean = false,
    val sendSimOptions: List<SmsSim> = emptyList(),
    val notice: Int? = null,
    val openInbox: Long = 0,
) {
    val inboxFilters: InboxFilters
        get() {
            val preferences = inboxPreferences ?: return InboxFilters()
            val saved = preferences.filters
            return saved.copy(
                sim = saved.sim?.takeIf { id -> sims.any { it.id == id } },
                category = saved.category?.takeIf { it in preferences.categories.values },
            )
        }
}

internal data class InboxTarget(val threadId: Long, val address: String, val messageId: Long)

internal fun SmsConversation.inboxTarget() = InboxTarget(latest.threadId, latest.address, latest.id)

internal enum class InboxOperation(val requiresRole: Boolean) {
    Read(true), Unread(true), Pin(false), Unpin(false), Mute(false), Unmute(false),
    Archive(false), Block(true), Unblock(true), Delete(true),
}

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
    data object ToggleThreadPin : SmsAction
    data class SetThreadSound(val threadId: Long, val sound: Uri?) : SmsAction
    data class SetThreadSim(val id: Int?) : SmsAction
    data class SetThreadCategory(val category: String?) : SmsAction
    data class SetThreadAppearance(val appearance: ThreadAppearance, val scale: Float?) : SmsAction
    data object StartThreadDelete : SmsAction
    data object ExitThreadDelete : SmsAction
    data class SelectThreadMessage(val threadId: Long, val id: Long) : SmsAction
    data object RequestThreadDelete : SmsAction
    data object DismissThreadDelete : SmsAction
    data object ConfirmThreadDelete : SmsAction
    data object ThreadSettingsUnavailable : SmsAction
    data class Search(val query: String) : SmsAction
    data class SearchContacts(val query: String) : SmsAction
    data class EditAddress(val address: String) : SmsAction
    data class EditBody(val body: String) : SmsAction
    data class ApplyInboxFilters(val filters: InboxFilters) : SmsAction
    data class SelectInboxThread(val target: InboxTarget) : SmsAction
    data object ClearInboxSelection : SmsAction
    data class LoadInboxBlockStatus(val target: InboxTarget) : SmsAction
    data class ApplyInboxOperation(val operation: InboxOperation, val target: InboxTarget? = null) : SmsAction
    data object ConfirmInboxDelete : SmsAction
    data object DismissInboxDelete : SmsAction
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
    private var inboxBlockLoad: Job? = null

    val conversations: Flow<PagingData<SmsConversation>> = pages(
        options = { state ->
            state.inboxPreferences?.takeIf { state.simsLoaded }?.let {
                val filters = state.inboxFilters
                InboxOptions(
                    state.query, state.access.contacts, filters, it.pinned,
                    filters.category?.let { name -> it.categories.filterValues { it == name }.keys },
                )
            }
        },
        query = InboxOptions::query,
        clearPendingResults = true,
    ) { services.paging.inbox(it.query, it.contacts, it.filters, it.pinned, it.categoryThreads) }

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
        observeThreadPreferences()
        viewModelScope.launch {
            services.settings.inboxPreferences
                .catch {
                    if (it is CancellationException) throw it
                    alert(R.string.settings_read_error)
                    emit(InboxPreferences())
                }
                .collect { preferences -> mutableState.update { it.copy(inboxPreferences = preferences) } }
        }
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
            simLoad?.cancel()
            simLoad = null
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
                simsLoaded = !access.sims || old.sims && current.simsLoaded,
                sims = current.sims.takeIf { access.sims }.orEmpty(),
                inboxSelection = current.inboxSelection.takeIf { access.read }.orEmpty(),
                inboxDelete = current.inboxDelete.takeIf { access.read && access.held }.orEmpty(),
                threadDeleteMode = current.threadDeleteMode && access.read && access.held,
                threadDeleteIds = current.threadDeleteIds.takeIf { access.read && access.held }.orEmpty(),
                threadDeleteConfirm = current.threadDeleteConfirm && access.read && access.held,
                notificationsEnabled = services.notifications.enabled(),
                threadReplyAllowed = current.threadReplyAllowed.takeIf { access.read },
                threadIncomingSubscriptionId = current.threadIncomingSubscriptionId.takeIf { access.read },
                threadBlocked = current.threadBlocked.takeIf { access.held },
                sendSimOptions = if (access.canSend && access.sims) current.sendSimOptions else emptyList(),
                recipients = if (access.contacts) current.recipients else null,
            )
        }
        if (old.held && !access.held) alert(R.string.sms_role_lost)
        observeSims(access.sims)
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
                if (current.threadDeleteMode) {
                    onAction(SmsAction.ExitThreadDelete)
                    return
                }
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
                    if (surface != SmsSurface.Inbox) clearInboxSelection()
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
            SmsAction.ToggleThreadPin -> {
                val thread = state.value.route as? SmsRoute.Thread ?: return
                val pinned = thread.id in state.value.inboxPreferences?.pinned.orEmpty()
                saveThreadSetting(thread.id) { services.settings.setThreadsPinned(setOf(thread.id), !pinned) }
            }
            is SmsAction.SetThreadSound -> {
                val thread = state.value.route as? SmsRoute.Thread ?: return
                if (action.threadId == thread.id) saveThreadSetting(thread.id) {
                    val sound = action.sound?.takeIf { it.scheme == "content" || it.scheme == "android.resource" }
                    services.settings.updateThreadPreferences(thread.id) { it.copy(sound = sound) }
                    withContext(Dispatchers.IO) { services.notifications.reconcile(refresh = true) }
                }
            }
            is SmsAction.SetThreadSim -> {
                val thread = state.value.route as? SmsRoute.Thread ?: return
                if (action.id == null || state.value.sims.any { it.id == action.id }) saveThreadSetting(thread.id) {
                    services.settings.updateThreadPreferences(thread.id) { it.copy(sendingSim = action.id) }
                }
            }
            is SmsAction.SetThreadCategory -> {
                val thread = state.value.route as? SmsRoute.Thread ?: return
                val cleaned = action.category?.trim()?.take(40)?.takeIf(String::isNotBlank)
                val normalized = cleaned?.let { PersianSearch.normalize(it) }
                if (cleaned != null && normalized.isNullOrBlank()) {
                    alert(R.string.sms_thread_category_invalid)
                    return
                }
                val existing = state.value.inboxPreferences?.categories.orEmpty().values.firstOrNull {
                    PersianSearch.normalize(it) == normalized
                }
                saveThreadSetting(thread.id) { services.settings.setThreadCategory(thread.id, existing ?: cleaned) }
            }
            is SmsAction.SetThreadAppearance -> {
                val thread = state.value.route as? SmsRoute.Thread ?: return
                val scale = action.scale?.takeIf(Float::isFinite)?.coerceIn(messageTextScaleRange)
                saveThreadSetting(thread.id) {
                    services.settings.updateThreadPreferences(thread.id) {
                        it.copy(appearance = action.appearance, textScale = scale)
                    }
                }
            }
            SmsAction.StartThreadDelete -> if (state.value.access.held && state.value.access.read) {
                mutableState.update { it.copy(threadDeleteMode = true) }
            }
            SmsAction.ExitThreadDelete -> if (!state.value.deletingMessages) {
                mutableState.update { it.copy(threadDeleteMode = false, threadDeleteIds = emptySet(), threadDeleteConfirm = false) }
            }
            is SmsAction.SelectThreadMessage -> mutableState.update {
                if (!it.threadDeleteMode || it.deletingMessages || (it.route as? SmsRoute.Thread)?.id != action.threadId) it
                else it.copy(threadDeleteIds = if (action.id in it.threadDeleteIds) it.threadDeleteIds - action.id else it.threadDeleteIds + action.id)
            }
            SmsAction.RequestThreadDelete -> if (state.value.threadDeleteIds.isNotEmpty() && !state.value.deletingMessages) {
                mutableState.update { it.copy(threadDeleteConfirm = true) }
            }
            SmsAction.DismissThreadDelete -> mutableState.update { it.copy(threadDeleteConfirm = false) }
            SmsAction.ConfirmThreadDelete -> deleteThreadMessages()
            SmsAction.ThreadSettingsUnavailable -> alert(R.string.sms_thread_action_error)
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
            is SmsAction.ApplyInboxFilters -> applyInboxFilters(action.filters)
            is SmsAction.SelectInboxThread -> toggleInboxSelection(action.target)
            SmsAction.ClearInboxSelection -> clearInboxSelection()
            is SmsAction.LoadInboxBlockStatus -> loadInboxBlockStatus(action.target)
            is SmsAction.ApplyInboxOperation -> {
                val targets = action.target?.let(::listOf) ?: state.value.inboxSelection.values.toList()
                if (action.operation == InboxOperation.Delete) {
                    if (state.value.access.held && !state.value.inboxActionRunning) {
                        mutableState.update { it.copy(inboxDelete = targets) }
                    }
                } else applyInboxOperation(action.operation, targets)
            }
            SmsAction.ConfirmInboxDelete -> {
                val targets = state.value.inboxDelete
                mutableState.update { it.copy(inboxDelete = emptyList()) }
                applyInboxOperation(InboxOperation.Delete, targets)
            }
            SmsAction.DismissInboxDelete -> mutableState.update { it.copy(inboxDelete = emptyList()) }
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
                inboxSelection = emptyMap(), inboxDelete = emptyList(),
                threadPreferences = if (nextThread?.id == previousThread?.id) it.threadPreferences else ThreadPreferences(),
                threadDeleteMode = false, threadDeleteIds = emptySet(), threadDeleteConfirm = false,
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

    private fun observeSims(enabled: Boolean) {
        if (!enabled || !foreground) {
            simLoad?.cancel()
            simLoad = null
            return
        }
        if (simLoad?.isActive == true) return
        simLoad = viewModelScope.launch {
            services.access.subscriptionChanges()
                .onStart { emit(Unit) }
                .conflate()
                .catch {
                    if (it is CancellationException) throw it
                    mutableState.update { it.copy(sims = emptyList(), simsLoaded = true) }
                }
                .collect {
                    val sims = withContext(Dispatchers.IO) {
                        try {
                            services.access.activeSims()
                        } catch (_: SecurityException) {
                            emptyList()
                        } catch (_: UnsupportedOperationException) {
                            emptyList()
                        }
                    }
                    mutableState.update { it.copy(sims = sims.takeIf { _ -> it.access.sims }.orEmpty(), simsLoaded = true) }
                }
        }
    }

    private fun applyInboxFilters(filters: InboxFilters) {
        val current = state.value
        val preferences = current.inboxPreferences ?: return
        val sim = filters.sim?.takeIf { id -> id == preferences.filters.sim || current.sims.any { it.id == id } }
        val category = filters.category?.takeIf { it in preferences.categories.values }
        viewModelScope.launch {
            try {
                services.settings.setInboxFilters(filters.copy(sim = sim, category = category))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.settings_write_error)
            }
        }
    }

    private fun clearInboxSelection() {
        mutableState.update { it.copy(inboxSelection = emptyMap(), inboxDelete = emptyList()) }
    }

    private fun toggleInboxSelection(target: InboxTarget) {
        if (state.value.inboxActionRunning) return
        mutableState.update {
            val selection = it.inboxSelection
            val id = target.threadId
            it.copy(inboxSelection = if (id in selection) selection - id else selection + (id to target))
        }
    }

    private fun loadInboxBlockStatus(target: InboxTarget) {
        inboxBlockLoad?.cancel()
        mutableState.update { it.copy(inboxBlocked = null) }
        if (!state.value.access.held) return
        val number = smsDestination(target.address) ?: return
        inboxBlockLoad = viewModelScope.launch {
            val blocked = try {
                services.blockedNumbers.status(number)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
            if (blocked != null) mutableState.update { it.copy(inboxBlocked = target.threadId to blocked) }
        }
    }

    private fun applyInboxOperation(operation: InboxOperation, targets: List<InboxTarget>) {
        val current = state.value
        if (targets.isEmpty() || current.inboxActionRunning || !current.access.read ||
            operation.requiresRole && !current.access.held
        ) return
        val ids = targets.mapTo(HashSet(), InboxTarget::threadId)
        mutableState.update { it.copy(inboxActionRunning = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    when (operation) {
                        InboxOperation.Read -> services.provider.markThreadsRead(ids)
                        InboxOperation.Unread -> {
                            val archived = targets.chunked(100).flatMap { chunk ->
                                services.metadata.archivedIds(chunk.map(InboxTarget::messageId))
                            }.toSet()
                            targets.filterNot { it.messageId in archived }.forEach {
                                services.provider.markUnread(it.threadId, it.messageId)
                            }
                        }
                        InboxOperation.Pin, InboxOperation.Unpin ->
                            services.settings.setThreadsPinned(ids, operation == InboxOperation.Pin)
                        InboxOperation.Mute, InboxOperation.Unmute ->
                            services.settings.setThreadsMuted(ids, operation == InboxOperation.Mute)
                        InboxOperation.Archive -> services.archiveThreads(ids)
                        InboxOperation.Block, InboxOperation.Unblock -> {
                            val blocked = operation == InboxOperation.Block
                            for (number in targets.map { requireNotNull(smsDestination(it.address)) }.distinct()) {
                                check(services.blockedNumbers.setBlocked(number, blocked) == blocked)
                            }
                        }
                        InboxOperation.Delete -> {
                            services.provider.deleteThreads(ids)
                            services.settings.forgetThreads(ids)
                        }
                    }
                    if (operation in setOf(InboxOperation.Read, InboxOperation.Mute, InboxOperation.Archive, InboxOperation.Delete)) {
                        services.notifications.reconcile()
                    }
                }
                mutableState.update { it.copy(inboxSelection = it.inboxSelection - ids) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.sms_thread_action_error)
            } finally {
                mutableState.update { it.copy(inboxActionRunning = false) }
            }
        }
    }

    private fun edit(update: (SmsDraft) -> SmsDraft) {
        mutableState.update { if (it.sending) it else it.copy(draft = update(it.draft)) }
    }

    private fun saveThreadSetting(threadId: Long, write: suspend () -> Unit) {
        if (!state.value.access.read) return
        viewModelScope.launch {
            try {
                write()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                if ((state.value.route as? SmsRoute.Thread)?.id == threadId) alert(R.string.settings_write_error)
            }
        }
    }

    private fun observeThreadPreferences() = viewModelScope.launch {
        state.map { (it.route as? SmsRoute.Thread)?.id?.takeIf { _ -> it.access.read } }
            .distinctUntilChanged().collectLatest { id ->
                if (id == null) return@collectLatest
                services.settings.threadPreferences(id).catch {
                    if (it is CancellationException) throw it
                    alert(R.string.settings_read_error)
                }.collect { profile ->
                    mutableState.update { current ->
                        if ((current.route as? SmsRoute.Thread)?.id == id) current.copy(threadPreferences = profile) else current
                    }
                }
            }
    }

    private fun deleteThreadMessages() {
        val snapshot = state.value
        val thread = snapshot.route as? SmsRoute.Thread ?: return
        if (!snapshot.access.held || !snapshot.access.read || !snapshot.threadDeleteConfirm ||
            snapshot.threadDeleteIds.isEmpty() || snapshot.deletingMessages
        ) return
        mutableState.update { it.copy(deletingMessages = true, threadDeleteConfirm = false) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    services.provider.deleteMessages(thread.id, snapshot.threadDeleteIds)
                    if (services.provider.threadAddress(thread.id) == null) services.settings.forgetThreads(setOf(thread.id))
                    services.notifications.reconcile()
                }
                mutableState.update { it.copy(threadDeleteMode = false, threadDeleteIds = emptySet()) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.sms_thread_action_error)
            } finally {
                mutableState.update { it.copy(deletingMessages = false) }
            }
        }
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
                        val preferred = thread?.let { services.settings.loadThreadPreferences(it.id).sendingSim }
                        sims.firstOrNull { it.id == preferred } ?: thread?.let {
                            val previous = services.provider.singleThreadSim(it.id)
                            sims.firstOrNull { sim -> sim.id == previous }
                        }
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

    private data class InboxOptions(
        val query: String,
        val contacts: Boolean,
        val filters: InboxFilters,
        val pinned: Set<Long>,
        val categoryThreads: Set<Long>?,
    )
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
