package org.persiansms.app.feature.sms

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.data.PersianSearch
import org.persiansms.app.data.sms.ArchivedMessage
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.sms.SmsAccess
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsRecipient
import org.persiansms.app.sms.SmsServices
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.SmsSimUnavailable
import java.util.UUID

internal enum class SmsSurface { Inbox, Archive, Contacts, Other }
internal enum class SmsPermission { Messages, Contacts, Sim, Notifications }

internal sealed interface SmsRoute {
    data object Inbox : SmsRoute
    data object Media : SmsRoute
    data class Thread(val id: Long, val address: String) : SmsRoute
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
    val conversations: List<SmsConversation> = emptyList(),
    val recipients: List<SmsRecipient>? = null,
    val recipientsFailed: Boolean = false,
    val recipientQuery: String = "",
    val messages: List<SmsMessageRow> = emptyList(),
    val archive: List<SmsMessageRow> = emptyList(),
    val media: List<MmsRecord> = emptyList(),
    val route: SmsRoute = SmsRoute.Inbox,
    val draft: SmsDraft = SmsDraft(),
    val query: String = "",
    val unreadOnly: Boolean = false,
    val inboxSim: Int? = null,
    val threadQuery: String = "",
    val archiveQuery: String = "",
    val more: Boolean = false,
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val loadMoreFailed: Boolean = false,
    val failed: Boolean = false,
    val sending: Boolean = false,
    val sendSimOptions: List<SmsSim> = emptyList(),
    val notice: Int? = null,
    val openInbox: Long = 0,
) {
    val canLoadMore: Boolean
        get() = access.read && more && !loading && !loadingMore && !failed
}

internal sealed interface SmsAction {
    data object RequestRole : SmsAction
    data object RequestInitialAccess : SmsAction
    data object OpenPermissionSettings : SmsAction
    data object Write : SmsAction
    data class WriteTo(val number: String) : SmsAction
    data class PickRecipient(val uri: Uri) : SmsAction
    data object RecipientPickFailed : SmsAction
    data object Media : SmsAction
    data object Back : SmsAction
    data object More : SmsAction
    data object Send : SmsAction
    data class SendUsingSim(val id: Int) : SmsAction
    data object CancelSendSim : SmsAction
    data object Retry : SmsAction
    data object DismissNotice : SmsAction
    data class RequestPermission(val permission: SmsPermission) : SmsAction
    data class SurfaceShown(val surface: SmsSurface) : SmsAction
    data class OpenThread(val row: SmsMessageRow) : SmsAction
    data class Search(val query: String) : SmsAction
    data class SearchContacts(val query: String) : SmsAction
    data class EditAddress(val address: String) : SmsAction
    data class EditBody(val body: String) : SmsAction
    data class InboxFilter(val unreadOnly: Boolean, val sim: Int?) : SmsAction
    data class Archive(val id: Long, val archived: Boolean) : SmsAction
    data class DownloadMms(val key: String) : SmsAction
    data class ExportMms(val key: String, val target: Uri) : SmsAction
}

internal class SmsViewModel(private val services: SmsServices) : ViewModel() {
    private val mutableState = MutableStateFlow(SmsUiState())
    val state = mutableState.asStateFlow()
    val contacts = services.contacts
    private var surface = SmsSurface.Other
    private var foreground = false
    private var limit = PAGE_SIZE
    private var load: Job? = null
    private var observer: Job? = null
    private var pendingRecovery: Job? = null
    private var contactLoad: Job? = null

    init {
        viewModelScope.launch { services.roleChanges.collectLatest { refreshAccess() } }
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
                SmsPermission.Notifications -> if (Build.VERSION.SDK_INT >= 33 &&
                    access.roleReady && access.held && !access.notifications
                ) {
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
            refreshAccess()
        } else {
            load?.cancel()
            contactLoad?.cancel()
            observer?.cancel()
            observer = null
        }
    }

    fun refreshAccess() {
        val old = mutableState.value.access
        val access = services.access.snapshot()
        mutableState.update { current ->
            current.copy(
                access = access,
                sendSimOptions = if (access.canSend && access.sims) current.sendSimOptions else emptyList(),
                recipients = if (access.contacts) current.recipients else null,
                conversations = if (access.read) current.conversations else emptyList(),
                messages = if (access.read) current.messages else emptyList(),
                archive = if (access.read) current.archive else emptyList(),
            )
        }
        if (old.held && !access.held) alert(R.string.sms_role_lost)
        viewModelScope.launch {
            val sims = withContext(Dispatchers.IO) {
                try {
                    services.access.activeSims()
                } catch (_: SecurityException) {
                    emptyList()
                } catch (_: UnsupportedOperationException) {
                    emptyList()
                }
            }
            val oldInboxSim = mutableState.value.inboxSim
            mutableState.update { current ->
                val available = if (current.access.sims) sims else emptyList()
                current.copy(sims = available, inboxSim = current.inboxSim?.takeIf { id -> available.any { it.id == id } })
            }
            if (surface == SmsSurface.Inbox && mutableState.value.inboxSim != oldInboxSim) refresh()
        }
        if (foreground && access.read && observer?.isActive != true) {
            observer = viewModelScope.launch {
                services.provider.changes()
                    .drop(1)
                    .catch { if (it is CancellationException) throw it else alert(R.string.sms_read_error) }
                    .collectLatest {
                        while (true) {
                            val running = load?.takeIf { it.isActive } ?: break
                            running.join()
                        }
                        refresh()
                    }
            }
        } else if (!access.read) {
            observer?.cancel()
        }
        if (pendingRecovery?.isActive != true) {
            pendingRecovery = viewModelScope.launch {
                try {
                    val mmsStored = services.mms.replayNotices()
                    val smsStored = !access.held || services.transport.replayPending()
                    if (!smsStored || !mmsStored) alert(R.string.sms_storage_error)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(R.string.sms_storage_error)
                }
            }
        }
        if (surface == SmsSurface.Contacts) refreshRecipients()
        refresh()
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
            SmsAction.More -> if (mutableState.value.canLoadMore) refresh(append = true)
            SmsAction.Send -> send()
            is SmsAction.SendUsingSim -> send(action.id)
            SmsAction.CancelSendSim -> mutableState.update { it.copy(sendSimOptions = emptyList()) }
            SmsAction.Retry -> refreshAccess()
            SmsAction.DismissNotice -> mutableState.update { it.copy(notice = null) }
            is SmsAction.SurfaceShown -> {
                if (surface != action.surface) {
                    surface = action.surface
                    limit = PAGE_SIZE
                    mutableState.update { it.copy(more = false) }
                    if (surface == SmsSurface.Contacts) refreshRecipients()
                    refresh()
                }
            }
            is SmsAction.OpenThread -> show(
                SmsRoute.Thread(action.row.threadId, action.row.address),
                SmsDraft(address = action.row.address),
            )
            is SmsAction.Search -> {
                limit = PAGE_SIZE
                mutableState.update {
                    when {
                        surface == SmsSurface.Archive -> it.copy(archiveQuery = action.query, more = false)
                        it.route is SmsRoute.Thread -> it.copy(threadQuery = action.query, more = false)
                        else -> it.copy(query = action.query, more = false)
                    }
                }
                refresh(debounce = true)
            }
            is SmsAction.SearchContacts -> mutableState.update { it.copy(recipientQuery = action.query) }
            is SmsAction.EditAddress -> edit { it.copy(address = action.address) }
            is SmsAction.EditBody -> edit { it.copy(body = action.body) }
            is SmsAction.InboxFilter -> {
                val current = state.value
                if (current.unreadOnly == action.unreadOnly && current.inboxSim == action.sim) return
                limit = PAGE_SIZE
                mutableState.update {
                    it.copy(unreadOnly = action.unreadOnly, inboxSim = action.sim, conversations = emptyList(), more = false)
                }
                refresh()
            }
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
            SmsAction.OpenPermissionSettings, is SmsAction.RequestPermission -> Unit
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

    private fun show(route: SmsRoute, draft: SmsDraft, external: Boolean = false) {
        limit = PAGE_SIZE
        mutableState.update {
            it.copy(
                route = route, draft = draft, messages = emptyList(), more = false, sendSimOptions = emptyList(),
                threadQuery = if (route == it.route) it.threadQuery else "",
                openInbox = if (external) System.nanoTime() else it.openInbox,
            )
        }
        refresh()
    }

    private fun edit(update: (SmsDraft) -> SmsDraft) {
        mutableState.update { if (it.sending) it else it.copy(draft = update(it.draft)) }
    }

    private fun send(selectedSim: Int? = null) {
        val snapshot = mutableState.value
        if (!snapshot.access.canSend || !snapshot.access.sims || snapshot.sending || snapshot.draft.body.isBlank()) return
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
                if (mutableState.value.draft.key != draft.key) return@launch
                if (sim == null) {
                    mutableState.update { it.copy(sendSimOptions = sims) }
                    return@launch
                }
                val message = services.transport.send(draft.address, draft.body, sim.id, draft.key)
                if (mutableState.value.draft.key == draft.key) {
                    show(SmsRoute.Thread(message.threadId, message.address), SmsDraft(address = message.address))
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
                services.metadata.archive(ArchivedMessage(action.id, System.currentTimeMillis()))
            } else {
                services.metadata.restore(action.id)
            }
            refresh()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            alert(R.string.sms_archive_error)
        }
    }

    private fun refresh(debounce: Boolean = false, append: Boolean = false) {
        load?.cancel()
        val snapshot = mutableState.value
        val currentSurface = surface
        val pageSize = if (append) PAGE_SIZE else limit
        if (!foreground || !snapshot.access.read || currentSurface == SmsSurface.Other || currentSurface == SmsSurface.Contacts ||
            (currentSurface == SmsSurface.Inbox && (snapshot.route == SmsRoute.Media || snapshot.route is SmsRoute.Composer))
        ) {
            mutableState.update { it.copy(loading = false, loadingMore = false, loadMoreFailed = false, failed = false) }
            return
        }
        mutableState.update { it.copy(loadingMore = append, loadMoreFailed = false) }
        load = viewModelScope.launch {
            if (debounce) delay(200)
            mutableState.update {
                val empty = if (currentSurface == SmsSurface.Inbox && snapshot.route == SmsRoute.Inbox) {
                    it.conversations.isEmpty()
                } else {
                    if (currentSurface == SmsSurface.Archive) it.archive.isEmpty() else it.messages.isEmpty()
                }
                it.copy(loading = empty, failed = false)
            }
            try {
                val updated = withContext(Dispatchers.IO) {
                    val archived = services.metadata.observeArchivedIds().first().toHashSet()
                    val query = when {
                        currentSurface == SmsSurface.Archive -> snapshot.archiveQuery
                        snapshot.route is SmsRoute.Thread -> snapshot.threadQuery
                        else -> snapshot.query
                    }
                    val search = PersianSearch(query)
                    val contactMatches = mutableMapOf<String, Boolean>()
                    val matchesContact: (String) -> Boolean = { address ->
                        snapshot.access.contacts && contactMatches.getOrPut(address) {
                            contacts.nameForSearch(address)?.let(search::matches) == true
                        }
                    }
                    when {
                        currentSurface == SmsSurface.Archive -> {
                            val loaded = if (append) snapshot.archive else emptyList()
                            val page = services.provider.messages(
                                null, archived, pageSize, search, matchesContact,
                                after = loaded.lastOrNull(),
                                loadedIds = loaded.mapTo(HashSet(loaded.size), SmsMessageRow::id),
                            )
                            SmsContent(messages = if (append) loaded + page.items else page.items, more = page.more)
                        }
                        snapshot.route is SmsRoute.Thread -> {
                            val loaded = if (append) snapshot.messages else emptyList()
                            val page = services.provider.messages(
                                snapshot.route.id, archived, pageSize, search, matchesContact,
                                after = loaded.lastOrNull(),
                                loadedIds = loaded.mapTo(HashSet(loaded.size), SmsMessageRow::id),
                            )
                            val address = snapshot.route.address.ifBlank { page.items.firstOrNull()?.address.orEmpty() }
                            ensureActive()
                            if (snapshot.access.held) services.provider.markRead(page.items)
                            page.items.forEach { services.notifications.dismissSms(it.id) }
                            SmsContent(
                                messages = if (append) loaded + page.items else page.items,
                                more = page.more,
                                address = address,
                            )
                        }
                        snapshot.route == SmsRoute.Inbox -> {
                            val loaded = if (append) snapshot.conversations else emptyList()
                            val page = services.provider.conversations(
                                search, archived, pageSize, matchesContact, snapshot.inboxSim, snapshot.unreadOnly,
                                after = loaded.lastOrNull()?.latest,
                                loadedThreads = loaded.mapTo(HashSet(loaded.size)) { it.latest.threadId },
                            )
                            SmsContent(conversations = if (append) loaded + page.items else page.items, more = page.more)
                        }
                        else -> SmsContent()
                    }
                }
                if (append) limit = updated.conversations?.size ?: updated.messages?.size ?: limit
                mutableState.update { current ->
                    val address = updated.address
                    val route = current.route
                    current.copy(
                        conversations = updated.conversations ?: current.conversations,
                        messages = if (currentSurface == SmsSurface.Inbox) {
                            updated.messages ?: current.messages
                        } else {
                            current.messages
                        },
                        archive = if (currentSurface == SmsSurface.Archive) {
                            updated.messages ?: current.archive
                        } else {
                            current.archive
                        },
                        more = updated.more,
                        loading = false,
                        loadingMore = false,
                        route = if (route is SmsRoute.Thread && address != null) route.copy(address = address) else route,
                        draft = if (address != null) current.draft.copy(address = address) else current.draft,
                    )
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update {
                    it.copy(loading = false, loadingMore = false, loadMoreFailed = append, failed = !append)
                }
            }
        }
    }

    private data class SmsContent(
        val conversations: List<SmsConversation>? = null,
        val messages: List<SmsMessageRow>? = null,
        val more: Boolean = false,
        val address: String? = null,
    )

    private companion object {
        const val PAGE_SIZE = 24
        val MMS_KEY = Regex("[a-f0-9]{64}")
    }
}
