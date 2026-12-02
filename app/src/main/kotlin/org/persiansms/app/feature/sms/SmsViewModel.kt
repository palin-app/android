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
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.InboxPreferences
import org.persiansms.app.text.PersianSearch
import org.persiansms.app.data.ThreadPreferences
import org.persiansms.app.data.ThreadDraft
import org.persiansms.app.data.messageTextScaleRange
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.sms.MMS_RETRY_AFTER_MILLIS
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsComposeRequest
import org.persiansms.app.sms.SmsKey
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsServices
import org.persiansms.app.sms.SmsSimUnavailable
import org.persiansms.app.sms.UnreadSms
import org.persiansms.app.sms.declaresNoSmsReplies
import org.persiansms.app.sms.key
import org.persiansms.app.sms.smsDestination
import java.util.UUID

internal class SmsViewModel(private val services: SmsServices) : ViewModel() {
    private val mutableState = MutableStateFlow(SmsUiState())
    private val threadSendRefresh = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    val state = mutableState.asStateFlow()
    val spamScan = services.classification.observeScan()
        .catch { if (it is CancellationException) throw it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val adaptiveSpam = services.adaptiveSpam.state
        .catch {
            if (it is CancellationException) throw it
            mutableState.update { state -> state.copy(adaptiveSpamLoadFailed = true) }
            alert(R.string.sms_storage_error)
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val contacts = services.contacts
    private val unsubscribe = BulkUnsubscribeUiModel(services.bulkUnsubscribe, viewModelScope)
    private var surface = SmsSurface.Other
    private var foreground = false
    private var pendingRecovery: Job? = null
    private var contactLoad: Job? = null
    private var simLoad: Job? = null
    private var blockStatusLoad: Job? = null
    private var inboxBlockLoad: Job? = null
    private val threadDrafts = mutableMapOf<Long, ThreadDraft>()
    private val draftWrites = mutableMapOf<Long, Job>()
    private val obsoleteDraftImages = mutableMapOf<Long, MutableSet<String>>()
    private var pendingSmsRetry: SmsMessageRow? = null

    val conversations = conversationPages(spam = false)
    val spamConversations = conversationPages(spam = true)
    val messages = threadPages(spam = false)
    val spamMessages = threadPages(spam = true)

    private fun conversationPages(spam: Boolean): Flow<PagingData<SmsConversation>> = pages(
        options = { state ->
            state.inboxPreferences?.takeIf { state.simsLoaded }?.let {
                InboxOptions(
                    if (spam) state.spamQuery else state.query, state.access.contacts, state.inboxFilters, it.pinned,
                    if (spam) state.spamStartRequest else state.inboxStartRequest,
                    spam && state.spamByMessage,
                )
            }
        },
        query = InboxOptions::query,
        clearPendingResults = true,
    ) {
        if (it.individual) services.paging.spamMessages(it.query, it.contacts, it.filters, it.pinned)
        else services.paging.conversations(it.query, it.contacts, it.filters, it.pinned, spam)
    }

    private fun threadPages(spam: Boolean): Flow<PagingData<SmsMessageRow>> = pages(
        options = { state ->
            val thread = when (val route = state.route) {
                is SmsRoute.Thread -> route
                is SmsRoute.Composer -> route.parent
                else -> null
            }
            thread?.takeIf { it.spam == spam }?.let {
                ThreadOptions(
                    it.id, state.threadQuery, state.access.contacts,
                    it.searchMatch.takeIf { _ -> state.threadQuery.isBlank() },
                )
            }
        },
        query = ThreadOptions::query,
    ) { options ->
        services.paging.thread(
            options.id, options.query, options.contacts, options.initialKey, spam,
            sendRefreshes = threadSendRefresh.filter { it == options.id && !spam }.map { Unit },
            sentMessageKey = {
                state.value.sentMessageScroll?.takeIf { it.threadId == options.id && !spam }?.key
            },
        )
    }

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
        viewModelScope.launch {
            unsubscribe.state.collect { bulk -> mutableState.update { it.copy(unsubscribe = bulk) } }
        }
        viewModelScope.launch {
            state.map { it.sims }.distinctUntilChanged().collect(unsubscribe::updateSims)
        }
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
            services.mms.observe()
                .catch { if (it is CancellationException) throw it else alert(R.string.sms_read_error) }
                .collectLatest { media ->
                    mutableState.update { it.copy(media = media) }
                    val earliest = media.filter { it.state == "sending" }.minOfOrNull(MmsRecord::startedAt)
                    if (earliest != null) {
                        delay((earliest + MMS_RETRY_AFTER_MILLIS - System.currentTimeMillis()).coerceAtLeast(0))
                        try {
                            services.mms.expirePendingSends()
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            alert(R.string.sms_storage_error)
                        }
                    }
                }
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
            (state.value.route as? SmsRoute.Thread)?.takeUnless { it.spam }?.let { saveDraft(it.id, immediate = true) }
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
                threadSelectionMode = current.threadSelectionMode && access.read,
                selectedMessageIds = current.selectedMessageIds.takeIf { access.read }.orEmpty(),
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
                    "thread" -> parts.getOrNull(1)?.toLongOrNull()?.takeIf { parts.size == 2 && it > 0 }?.let { id ->
                        show(SmsRoute.Thread(id, ""), SmsDraft(), external = true)
                    }
                    "media" -> {
                        if (parts.size != 2) return
                        services.notifications.dismissMms(parts[1])
                        show(SmsRoute.Media, SmsDraft(), external = true)
                    }
                    "inbox" -> if (parts == listOf("inbox", "0")) show(SmsRoute.Inbox, SmsDraft(), external = true)
                    "unsubscribe" -> if (parts.size == 1) {
                        show(SmsRoute.Inbox, SmsDraft())
                        unsubscribe.onAction(SmsAction.Unsubscribe.Open)
                    }
                }
            }
            intent.action == Intent.ACTION_SENDTO -> {
                val request = SmsComposeRequest.from(intent) ?: return
                show(SmsRoute.Composer(), SmsDraft(address = request.address, body = request.body), external = true)
                if (request.attachmentUnsupported) alert(R.string.sms_attachment_unsupported)
            }
        }
    }

    fun onAction(action: SmsAction) {
        when (action) {
            SmsAction.ToggleSpamListMode -> mutableState.update {
                it.copy(spamByMessage = !it.spamByMessage, inboxSelection = emptyMap())
            }
            is SmsAction.JumpToConversationStart -> mutableState.update {
                if (action.spam) it.copy(spamStartRequest = it.spamStartRequest + 1)
                else it.copy(inboxStartRequest = it.inboxStartRequest + 1)
            }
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
            SmsAction.Media -> {
                show(SmsRoute.Media, SmsDraft())
                viewModelScope.launch {
                    try {
                        services.mms.replayNotices()
                    } catch (error: Exception) {
                        if (error is CancellationException) throw error
                        alert(R.string.sms_storage_error)
                    }
                }
            }
            SmsAction.Back -> {
                val current = mutableState.value
                if (current.threadSelectionMode) {
                    onAction(SmsAction.ExitThreadSelection)
                    return
                }
                if (!current.sending) {
                    val parent = (current.route as? SmsRoute.Composer)?.parent
                    show(parent ?: SmsRoute.Inbox, SmsDraft(address = parent?.address.orEmpty()))
                }
            }
            SmsAction.Send -> send()
            is SmsAction.SendUsingSim -> send(action.id)
            SmsAction.CancelSendSim -> {
                pendingSmsRetry = null
                mutableState.update { it.copy(sendSimOptions = emptyList()) }
            }
            SmsAction.Retry -> refreshAccess()
            SmsAction.DismissNotice -> mutableState.update { it.copy(notice = null) }
            is SmsAction.SurfaceShown -> {
                if (surface != action.surface) {
                    surface = action.surface
                    clearInboxSelection()
                    if (surface == SmsSurface.Contacts) refreshRecipients()
                }
            }
            is SmsAction.OpenThread -> show(
                SmsRoute.Thread(action.row.threadId, action.row.address, action.row.key.takeIf { action.fromSearch }, action.spam),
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
            SmsAction.StartThreadSelection -> if (state.value.access.read && state.value.route is SmsRoute.Thread) {
                mutableState.update { it.copy(threadSelectionMode = true) }
            }
            SmsAction.ExitThreadSelection -> if (!state.value.threadActionRunning) {
                mutableState.update { it.copy(threadSelectionMode = false, selectedMessageIds = emptySet(), threadDeleteConfirm = false) }
            }
            is SmsAction.SelectThreadMessage -> mutableState.update {
                if (!it.access.read || it.threadActionRunning || (it.route as? SmsRoute.Thread)?.id != action.threadId) it
                else {
                    val ids = it.selectedMessageIds
                    it.copy(threadSelectionMode = true, selectedMessageIds = if (action.id in ids) ids - action.id else ids + action.id)
                }
            }
            SmsAction.RequestThreadDelete -> if (state.value.selectedMessageIds.isNotEmpty() && !state.value.threadActionRunning) {
                mutableState.update { it.copy(threadDeleteConfirm = true) }
            }
            SmsAction.DismissThreadDelete -> mutableState.update { it.copy(threadDeleteConfirm = false) }
            SmsAction.ConfirmThreadDelete -> deleteThreadMessages()
            SmsAction.ThreadSettingsUnavailable -> alert(R.string.sms_thread_action_error)
            is SmsAction.Search -> {
                mutableState.update {
                    when {
                        it.route is SmsRoute.Thread -> it.copy(threadQuery = action.query, sentMessageScroll = null)
                        surface == SmsSurface.Spam -> it.copy(spamQuery = action.query)
                        else -> it.copy(query = action.query)
                    }
                }
            }
            is SmsAction.SearchContacts -> mutableState.update { it.copy(recipientQuery = action.query) }
            is SmsAction.EditAddress -> edit { it.copy(address = action.address) }
            is SmsAction.EditBody -> edit(whileSending = true) { it.copy(body = action.body) }
            is SmsAction.FinishThreadSendScroll -> mutableState.update {
                if (it.sentMessageScroll?.key == action.key) it.copy(sentMessageScroll = null) else it
            }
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
            is SmsAction.ChangeMessageSpam -> changeMessageSpam(action)
            SmsAction.ScanSpamHistory -> changeSpamScan(pause = false)
            SmsAction.RestoreSpamNotices -> restoreSpamNotices()
            is SmsAction.Adaptive -> changeAdaptiveSpam(action)
            SmsAction.PauseSpamHistory -> changeSpamScan(pause = true)
            is SmsAction.Unsubscribe -> unsubscribe.onAction(action)
            is SmsAction.PickMmsImage -> pickMmsImage(action.uri)
            SmsAction.RemoveMmsImage -> edit { it.copy(image = null) }
            is SmsAction.RetryFailedSms -> {
                val current = state.value
                if (current.access.canSend && !current.sending && !current.preparingMms && current.sendSimOptions.isEmpty() &&
                    (current.route as? SmsRoute.Thread)?.id == action.message.threadId
                ) {
                    if (!current.access.sims) {
                        alert(R.string.sms_sim_required)
                        return
                    }
                    pendingSmsRetry = action.message
                    send()
                }
            }
            is SmsAction.PreviewMms -> viewModelScope.launch {
                try {
                    val preview = services.mms.preview(action.key)
                    if (state.value.route == SmsRoute.Media) {
                        if (preview == null) alert(R.string.mms_preview_unavailable)
                        else mutableState.update { it.copy(mmsPreview = preview) }
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(R.string.mms_preview_unavailable)
                }
            }
            SmsAction.CloseMmsPreview -> mutableState.update { it.copy(mmsPreview = null) }
            is SmsAction.RetryMms -> viewModelScope.launch {
                try {
                    if (!services.mms.retrySend(action.key)) alert(R.string.mms_send_error)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(if (error is SmsSimUnavailable) R.string.sms_sim_required else R.string.mms_send_error)
                }
            }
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

    private fun show(route: SmsRoute, draft: SmsDraft, external: Boolean = false) {
        val current = state.value
        val leaving = (current.route as? SmsRoute.Thread)?.takeUnless { it.spam }
        val entering = (route as? SmsRoute.Thread)?.takeUnless { it.spam }
        if (leaving != null) saveDraft(leaving.id, immediate = true)
        if (leaving == null && !current.sending && current.draft.image != null && current.draft.image != draft.image) {
            viewModelScope.launch { services.mms.removeDraftImage(checkNotNull(current.draft.image)) }
        }
        pendingSmsRetry = null
        val saved = entering?.let { threadDrafts[it.id] }
        val restored = if (saved == null) draft else draft.copy(body = saved.body, image = saved.image)
        mutableState.update {
            val previousThread = (it.route as? SmsRoute.Thread) ?: (it.route as? SmsRoute.Composer)?.parent
            val nextThread = (route as? SmsRoute.Thread) ?: (route as? SmsRoute.Composer)?.parent
            val sameThread = nextThread != null && nextThread == previousThread
            it.copy(
                route = route, draft = restored, sendSimOptions = emptyList(), mmsPreview = null,
                inboxSelection = emptyMap(), inboxDelete = emptyList(),
                threadPreferences = if (nextThread?.id == previousThread?.id) it.threadPreferences else ThreadPreferences(),
                threadSelectionMode = false, selectedMessageIds = emptySet(), threadDeleteConfirm = false,
                threadBlocked = it.threadBlocked.takeIf { sameThread },
                threadBlockUpdating = sameThread && it.threadBlockUpdating,
                threadMuted = it.threadMuted.takeIf { nextThread != null && nextThread.id == previousThread?.id },
                threadIncomingSubscriptionId = it.threadIncomingSubscriptionId.takeIf {
                    nextThread != null && nextThread.id == previousThread?.id
                },
                threadQuery = if (sameThread) it.threadQuery else "",
                threadReplyAllowed = it.threadReplyAllowed.takeIf { _ ->
                    sameThread && nextThread?.address?.isNotBlank() == true
                },
                sentMessageScroll = null,
                openInbox = if (external) System.nanoTime() else it.openInbox,
            )
        }
        if (entering != null && saved == null) {
            viewModelScope.launch {
                try {
                    val stored = services.settings.loadThreadDraft(entering.id)
                    if (state.value.draft.key != restored.key || entering.id in threadDrafts) return@launch
                    if (stored != ThreadDraft()) {
                        threadDrafts[entering.id] = stored
                        mutableState.update { it.copy(draft = it.draft.copy(body = stored.body, image = stored.image)) }
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(R.string.settings_read_error)
                }
            }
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
        viewModelScope.launch {
            try {
                services.settings.setInboxFilters(filters.copy(sim = sim))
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
        if (targets.isEmpty() || current.inboxActionRunning || current.threadActionRunning || !current.access.read ||
            operation.requiresRole && !current.access.held
        ) return
        val ids = targets.mapTo(HashSet(), InboxTarget::threadId)
        mutableState.update { it.copy(inboxActionRunning = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    when (operation) {
                        InboxOperation.Read -> services.markInboxThreadsRead(ids)
                        InboxOperation.Unread -> services.markInboxMessagesUnread(
                            targets.map { UnreadSms(it.messageId, it.threadId) },
                        )
                        InboxOperation.Pin, InboxOperation.Unpin ->
                            services.settings.setThreadsPinned(ids, operation == InboxOperation.Pin)
                        InboxOperation.Mute, InboxOperation.Unmute ->
                            services.settings.setThreadsMuted(ids, operation == InboxOperation.Mute)
                        InboxOperation.MoveToSpam, InboxOperation.NotSpam ->
                            if (!services.changeConversationSpam(ids, spam = operation == InboxOperation.MoveToSpam)) {
                                alert(spamContactProtectionMessage())
                            }
                        InboxOperation.Block, InboxOperation.Unblock -> {
                            val blocked = operation == InboxOperation.Block
                            for (number in targets.map { requireNotNull(smsDestination(it.address)) }.distinct()) {
                                check(services.blockedNumbers.setBlocked(number, blocked) == blocked)
                            }
                        }
                        InboxOperation.Delete -> {
                            services.deleteInboxThreads(ids)
                            services.forgetRemovedThreads(ids)
                        }
                    }
                    if (operation in setOf(InboxOperation.Read, InboxOperation.Mute, InboxOperation.Delete)) {
                        services.notifications.reconcile()
                    }
                }
                mutableState.update { it.copy(inboxSelection = it.inboxSelection - ids) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                val message = when (operation) {
                    InboxOperation.MoveToSpam, InboxOperation.NotSpam -> R.string.sms_spam_error
                    else -> R.string.sms_thread_action_error
                }
                alert(message)
            } finally {
                mutableState.update { it.copy(inboxActionRunning = false) }
            }
        }
    }

    private fun edit(whileSending: Boolean = false, update: (SmsDraft) -> SmsDraft) {
        val current = state.value
        if (current.sending && !(whileSending && current.canEditWhileSending)) return
        val next = update(current.draft)
        mutableState.update { it.copy(draft = next) }
        val thread = current.route as? SmsRoute.Thread
        val imageChanged = next.image != current.draft.image
        if (imageChanged) current.draft.image?.let { discardDraftImage(thread?.id, it) }
        if (thread != null && (next.body != current.draft.body || imageChanged)) {
            threadDrafts[thread.id] = ThreadDraft(next.body, next.image)
            saveDraft(thread.id, immediate = imageChanged)
        }
    }

    private fun saveDraft(id: Long, immediate: Boolean = false) {
        val draft = threadDrafts[id] ?: return
        draftWrites.remove(id)?.cancel()
        draftWrites[id] = viewModelScope.launch {
            if (!immediate) delay(250)
            try {
                services.settings.saveThreadDraft(id, draft)
                if (threadDrafts[id] == draft) {
                    obsoleteDraftImages.remove(id)?.forEach { services.mms.removeDraftImage(it) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.settings_write_error)
            }
        }
    }

    private fun discardDraftImage(id: Long?, image: String) {
        if (id == null) viewModelScope.launch { services.mms.removeDraftImage(image) }
        else obsoleteDraftImages.getOrPut(id) { mutableSetOf() }.add(image)
    }

    private fun pickMmsImage(uri: Uri) {
        val snapshot = state.value
        if (snapshot.sending || snapshot.preparingMms || !snapshot.access.canSend) return
        mutableState.update { it.copy(preparingMms = true) }
        viewModelScope.launch {
            try {
                val image = services.mms.stageImage(uri)
                val current = state.value
                if (current.draft.key == snapshot.draft.key && !current.sending) {
                    edit { it.copy(image = image) }
                } else {
                    services.mms.removeDraftImage(image)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.mms_pick_error)
            } finally {
                mutableState.update { it.copy(preparingMms = false) }
            }
        }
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
        if (thread.spam || !snapshot.access.held || !snapshot.access.read || !snapshot.threadDeleteConfirm ||
            snapshot.selectedMessageIds.isEmpty() || snapshot.threadActionRunning
        ) return
        mutableState.update { it.copy(threadActionRunning = true, threadDeleteConfirm = false) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    services.deleteInboxMessages(thread.id, snapshot.selectedMessageIds)
                    services.forgetRemovedThreads(setOf(thread.id))
                    services.notifications.reconcile()
                }
                mutableState.update { it.copy(threadSelectionMode = false, selectedMessageIds = emptySet()) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.sms_thread_action_error)
            } finally {
                mutableState.update { it.copy(threadActionRunning = false) }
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
        val retry = pendingSmsRetry
        if (!snapshot.access.canSend || !snapshot.access.sims || snapshot.sending || snapshot.preparingMms) return
        if (retry == null && snapshot.draft.body.isBlank() && snapshot.draft.image == null) return
        if (retry == null && snapshot.route is SmsRoute.Thread && snapshot.threadReplyAllowed != true) return
        if (selectedSim != null && snapshot.sendSimOptions.none { it.id == selectedSim }) return
        if (selectedSim == null && snapshot.sendSimOptions.isNotEmpty()) return
        val draft = if (retry == null) snapshot.draft else SmsDraft(address = retry.address, body = retry.body)
        var waitingForSim = false
        mutableState.update { it.copy(sending = true, sendSimOptions = emptyList()) }
        viewModelScope.launch {
            try {
                if (retry != null) {
                    if (services.failedSms(retry.id) == null) return@launch
                    if (services.isBulkUnsubscribeSms(retry.id)) {
                        alert(R.string.sms_unsubscribe_retry_blocked)
                        return@launch
                    }
                }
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
                        val original = retry?.let { services.transport.originalSubscription(it.id) }
                        val preferred = original?.takeIf { id -> sims.any { it.id == id } }
                            ?: thread?.let { services.settings.loadThreadPreferences(it.id).sendingSim }
                        sims.firstOrNull { it.id == preferred } ?: thread?.let {
                            val previous = services.singleThreadSim(it.id)
                            sims.firstOrNull { sim -> sim.id == previous }
                        }
                    }
                }
                val current = state.value
                if (current.draft.key != snapshot.draft.key ||
                    retry == null && current.route is SmsRoute.Thread && current.threadReplyAllowed != true
                ) return@launch
                if (sim == null) {
                    waitingForSim = true
                    mutableState.update { it.copy(sendSimOptions = sims) }
                    return@launch
                }
                if (draft.image != null) {
                    val submitted = services.mms.send(draft.address, draft.body, draft.image, sim.id, draft.key)
                    if (submitted) {
                        clearSubmittedDraft(snapshot)
                        renewDraftKey(snapshot)
                        alert(R.string.mms_sending)
                    } else {
                        renewDraftKey(snapshot)
                        alert(R.string.mms_send_error)
                    }
                } else {
                    val message = services.transport.send(draft.address, draft.body, sim.id, draft.key)
                    if (message.delivery == SmsDelivery.Failed) {
                        if (retry == null) renewDraftKey(snapshot)
                        alert(R.string.sms_send_error)
                    } else {
                        finishSmsSend(snapshot, message, retry != null)
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(
                    when (error) {
                        is SmsSimUnavailable -> R.string.sms_sim_required
                        else -> if (draft.image != null) R.string.mms_send_error
                            else if (error is IllegalArgumentException) R.string.sms_invalid_message else R.string.sms_send_error
                    },
                )
            } finally {
                if (!waitingForSim) pendingSmsRetry = null
                mutableState.update { it.copy(sending = false) }
            }
        }
    }

    private fun finishSmsSend(snapshot: SmsUiState, message: SmsMessageRow, retry: Boolean) {
        if (!retry) clearSubmittedDraft(snapshot)
        val current = state.value
        if (current.draft.key != snapshot.draft.key) return
        val thread = current.route as? SmsRoute.Thread
        if (thread?.id == message.threadId && !thread.spam) {
            if (retry && current.threadQuery.isNotBlank()) return
            mutableState.update {
                it.copy(
                    route = thread.copy(searchMatch = null),
                    threadQuery = "",
                    draft = if (retry) it.draft else it.draft.copy(key = UUID.randomUUID().toString()),
                    sentMessageScroll = SentMessageScroll(thread.id, message.key),
                )
            }
            threadSendRefresh.tryEmit(thread.id)
        } else if (!retry) {
            show(SmsRoute.Thread(message.threadId, message.address), SmsDraft(address = message.address))
        }
    }

    private fun clearSubmittedDraft(snapshot: SmsUiState) {
        val thread = snapshot.route as? SmsRoute.Thread
        val submitted = ThreadDraft(snapshot.draft.body, snapshot.draft.image)
        fun matches(current: SmsDraft) =
            current.key == snapshot.draft.key && current.body == submitted.body && current.image == submitted.image
        if (thread != null && (threadDrafts[thread.id] == submitted ||
                threadDrafts[thread.id] == null && matches(state.value.draft))
        ) {
            snapshot.draft.image?.let { discardDraftImage(thread.id, it) }
            threadDrafts[thread.id] = ThreadDraft()
            saveDraft(thread.id, immediate = true)
        } else if (thread == null) {
            snapshot.draft.image?.let { discardDraftImage(null, it) }
        }
        mutableState.update {
            if (matches(it.draft)) it.copy(draft = it.draft.copy(body = "", image = null)) else it
        }
    }

    private fun renewDraftKey(snapshot: SmsUiState) {
        mutableState.update {
            if (it.draft.key == snapshot.draft.key) it.copy(draft = it.draft.copy(key = UUID.randomUUID().toString())) else it
        }
    }

    private fun changeSpamScan(pause: Boolean) {
        val snapshot = state.value
        if (!snapshot.access.read || snapshot.restoringSpamNotices || snapshot.spamScanUpdating) return
        mutableState.update { it.copy(spamScanUpdating = true, spamScanCommandFailed = false) }
        viewModelScope.launch {
            try {
                if (pause) services.classification.stop(ScanStatus.PAUSED) else services.classification.start()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(spamScanCommandFailed = true) }
            } finally {
                mutableState.update { it.copy(spamScanUpdating = false) }
            }
        }
    }

    private fun changeAdaptiveSpam(action: SmsAction.Adaptive) {
        if (state.value.adaptiveSpamBusy) return
        mutableState.update { it.copy(adaptiveSpamBusy = true, adaptiveSpamActionFailed = false) }
        viewModelScope.launch {
            try {
                val adaptive = services.adaptiveSpam
                when (action) {
                    is SmsAction.Adaptive.Learning -> adaptive.setLearning(action.enabled)
                    is SmsAction.Adaptive.History -> adaptive.setHistory(action.enabled)
                    is SmsAction.Adaptive.EnableRule -> adaptive.setEnabled(action.key, action.enabled)
                    is SmsAction.Adaptive.RemoveRule -> adaptive.remove(action.key)
                    SmsAction.Adaptive.Undo -> adaptive.undo()
                    SmsAction.Adaptive.Reset -> adaptive.reset()
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(adaptiveSpamActionFailed = true) }
            } finally {
                mutableState.update { it.copy(adaptiveSpamBusy = false) }
            }
        }
    }

    private fun restoreSpamNotices() {
        val snapshot = state.value
        if (!snapshot.access.read || snapshot.restoringSpamNotices || snapshot.spamScanUpdating ||
            spamScan.value?.status == ScanStatus.RUNNING
        ) return
        mutableState.update {
            it.copy(restoringSpamNotices = true, restoreSpamNoticesFailed = false, restoredSpamNoticeCount = null)
        }
        viewModelScope.launch {
            try {
                val count = services.classification.restoreTransactionNotices()
                mutableState.update { it.copy(restoredSpamNoticeCount = count) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(restoreSpamNoticesFailed = true) }
            } finally {
                mutableState.update { it.copy(restoringSpamNotices = false) }
            }
        }
    }

    private fun changeMessageSpam(action: SmsAction.ChangeMessageSpam) {
        val snapshot = state.value
        val thread = snapshot.route as? SmsRoute.Thread
        val fromSpamList = surface == SmsSurface.Spam && snapshot.route == SmsRoute.Inbox &&
            snapshot.spamByMessage && action.id != null
        val ids = action.id?.let(::setOf) ?: snapshot.selectedMessageIds
        if ((!fromSpamList && action.threadId != thread?.id) || !snapshot.access.read || snapshot.threadActionRunning ||
            snapshot.inboxActionRunning || ids.isEmpty()
        ) return
        mutableState.update { it.copy(threadActionRunning = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    services.changeMessageSpam(action.threadId, ids, spam = thread?.spam == false)
                }
                mutableState.update {
                    if (it.draft.key != snapshot.draft.key || action.id != null) it else
                        it.copy(threadSelectionMode = false, selectedMessageIds = emptySet(), threadDeleteConfirm = false)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.sms_spam_error)
            } finally {
                mutableState.update { it.copy(threadActionRunning = false) }
            }
        }
    }

    private fun spamContactProtectionMessage(): Int =
        if (services.access.snapshot().contacts) R.string.sms_spam_contact_protected
        else R.string.sms_spam_contacts_permission

    private fun watchThreadReplies() = viewModelScope.launch {
        state.map { snapshot ->
            val thread = snapshot.route as? SmsRoute.Thread
            thread?.takeIf { !it.spam && snapshot.access.read }
        }.distinctUntilChanged().collectLatest { thread ->
            if (thread != null) {
                try {
                    val muted = services.settings.isThreadMuted(thread.id)
                    mutableState.update {
                        if (it.route == thread) it.copy(threadMuted = muted) else it
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(R.string.settings_read_error)
                }
                services.messageChanges.conflate().collect {
                    updateThreadReply(thread)
                }
            }
        }
    }

    private suspend fun updateThreadReply(thread: SmsRoute.Thread) {
        try {
            val context = withContext(Dispatchers.IO) { services.threadReplyContext(thread.id) }
            val address = thread.address.ifBlank {
                context?.address.orEmpty()
            }
            val allowed = smsDestination(address) != null && withContext(Dispatchers.Default) {
                context?.incomingBody?.let(::declaresNoSmsReplies) != true
            }
            mutableState.update { current ->
                if (current.route != thread || !current.access.read) {
                    current
                } else {
                    current.copy(
                        route = thread.copy(address = address),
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
                if (current.route == thread && current.access.read && current.threadReplyAllowed == null) {
                    current.copy(threadReplyAllowed = smsDestination(thread.address) != null)
                } else current
            }
        }
    }

    private fun markVisible(action: SmsAction.MessagesVisible) {
        val snapshot = state.value
        val thread = snapshot.route as? SmsRoute.Thread ?: return
        if (!foreground || !snapshot.access.held || !snapshot.access.read || thread.id != action.threadId) return
        val unread = action.rows.filter(VisibleSms::unread).mapTo(HashSet(), VisibleSms::id)
        if (unread.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                services.markRead(action.threadId, unread, thread.spam)
                if (!thread.spam) services.notifications.reconcile()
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
        val startRequest: Int,
        val individual: Boolean,
    )
    private data class ThreadOptions(
        val id: Long,
        val query: String,
        val contacts: Boolean,
        val initialKey: SmsKey?,
    )

}
