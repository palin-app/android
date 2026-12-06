package org.persiansms.app.feature.sms

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.map
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.diagnostics.ClassificationFeedback
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticResult
import org.persiansms.app.diagnostics.DiagnosticStage
import org.persiansms.app.diagnostics.Diagnostics
import org.persiansms.app.diagnostics.sanitizeDiagnosticExcerpt
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import org.persiansms.app.sms.classification.classifyOrNull
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.InboxPreferences
import org.persiansms.app.sms.prepareBody
import org.persiansms.app.text.PersianSearch
import org.persiansms.app.data.ThreadPreferences
import org.persiansms.app.data.ThreadDraft
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsBackupResult
import org.persiansms.app.sms.SmsChange
import org.persiansms.app.sms.SmsChangeOrigin
import org.persiansms.app.sms.SmsChangeType
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsComposeRequest
import org.persiansms.app.sms.SmsKey
import org.persiansms.app.sms.MAX_SMS_CHANGE_IDS
import org.persiansms.app.sms.SmsReadResult
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsServices
import org.persiansms.app.sms.SmsSimUnavailable
import org.persiansms.app.sms.UnreadSms
import org.persiansms.app.sms.declaresNoSmsReplies
import org.persiansms.app.sms.key
import org.persiansms.app.sms.smsDestination
import java.util.UUID

internal class SmsViewModel(private val services: SmsServices) : ViewModel() {
    private var reportJob: Job? = null
    private var reportSource: SmsMessageRow? = null
    private var backupJob: Job? = null
    private var dailyOpen: PendingDailyOpen? = null
    private val mutableState = MutableStateFlow(SmsUiState())
    private val threadSendRefresh = MutableSharedFlow<Long>(extraBufferCapacity = 1)
    val state = mutableState.asStateFlow()
    val spamScan = services.classification.observeScan()
        .catch { if (it is CancellationException) throw it }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val adaptiveSpam = services.adaptiveSpam.state
        .onEach {
            mutableState.update { if (it.adaptiveSpamLoadFailed) it.copy(adaptiveSpamLoadFailed = false) else it }
        }
        .catch {
            if (it is CancellationException) throw it
            mutableState.update { state -> state.copy(adaptiveSpamLoadFailed = true) }
            alert(R.string.sms_storage_error)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000), null)
    val contacts = services.contacts
    private val unsubscribe by lazy {
        val model = BulkUnsubscribeUiModel(services.bulkUnsubscribe, viewModelScope)
        model.updateSims(state.value.sims)
        viewModelScope.launch {
            model.state.collect { bulk -> mutableState.update { it.copy(unsubscribe = bulk) } }
        }
        viewModelScope.launch {
            state.map { it.sims }.distinctUntilChanged().collect(model::updateSims)
        }
        model
    }
    private var surface = SmsSurface.Other
    private val foreground = MutableStateFlow(false)
    private val conversationTransition = MutableStateFlow(false)
    private val readQueue = LinkedHashMap<ReadScope, PendingReads>()
    private var readContext: ReadContext? = null
    private var readEpoch = 0L
    private val readWork = Channel<Unit>(Channel.CONFLATED)
    private val foregroundSurface = MutableStateFlow(SmsSurface.Other)
    private var pendingRecovery: Job? = null
    private var notificationStatusLoad: Job? = null
    private var simLoad: Job? = null
    private var blockStatusLoad: Job? = null
    private var inboxBlockLoad: Job? = null
    private val threadDrafts = mutableMapOf<Long, ThreadDraft>()
    private val draftWrites = mutableMapOf<Long, Job>()
    private var pendingSmsRetry: SmsMessageRow? = null

    val conversations = conversationPages(spam = false)
    val spamConversations = conversationPages(spam = true)
    val messages = threadPages(spam = false)
    val spamMessages = threadPages(spam = true)
    val dailyInboxRequest = state.combine(services.inboxDays) { snapshot, day ->
        val section = snapshot.dailyInboxSection
        if (!snapshot.access.read || section == null || day == null) null
        else DailyInboxRequest(section, day, snapshot.readAccessGeneration)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val dailyInboxMessages = requestedPages(
        requests = dailyInboxRequest.map { request -> request?.let { it to it.accessGeneration } },
        query = { "" },
        retainInactive = false,
    ) {
        services.dailyInboxMessages(
            spam = it.section == DailyInboxSection.Spam,
            day = it.day,
            active = foregroundSurface.map { surface -> surface == SmsSurface.Inbox }
                .stateIn(this, SharingStarted.Eagerly, foregroundSurface.value == SmsSurface.Inbox),
        )
    }
    val folderPickerPages = requestedPages(
        options = SmsUiState::folderPagingRequest,
        query = FolderPickerOptions::query,
        searchDelay = 160,
        retainInactive = false,
    ) {
        services.paging.conversations(
            it.query, it.contactsRevision != null, InboxFilters(), emptySet(), spam = false, excludedFolderThreads = it.members,
            active = state.combine(foregroundSurface) { snapshot, surface ->
                surface == SmsSurface.Inbox && snapshot.route == SmsRoute.Inbox && snapshot.folderPicker != null
            }.stateIn(this, SharingStarted.Eagerly, false),
        )
    }

    private fun conversationPages(spam: Boolean) = requestedPages(
        options = { it.inboxPagingRequest(spam) },
        query = InboxOptions::query,
        searchDelay = 60,
    ) { options ->
        val active = combine(state, foregroundSurface, conversationTransition) { snapshot, surface, moving ->
            snapshot.access.read && snapshot.route == SmsRoute.Inbox && surface == smsSurface(options.spam) && !moving
        }.stateIn(this, SharingStarted.Eagerly, false)
        if (options.individual) {
            services.paging.spamMessages(options.query, options.contactsRevision != null, options.filters, options.pinned, active)
        } else {
            val conversations = services.paging.conversations(
                options.query, options.contactsRevision != null, options.filters, options.pinned, options.spam, options.folderThreads,
                active = active,
            )
            if (options.folder == null) conversations
            else conversations.map { page -> page.map { it.copy(folder = options.folder) } }
        }
    }

    private fun threadPages(spam: Boolean) = requestedPages(
        options = { it.threadPagingRequest(spam) },
        query = ThreadOptions::query,
    ) { options ->
        services.paging.thread(
            options.id, options.query, options.contactsRevision != null, options.initialKey, spam,
            sendRefreshes = threadSendRefresh.filter { it == options.id && !spam }.map {
                SmsChange(SmsChangeOrigin.App, SmsChangeType.Sent, threadIds = setOf(it))
            },
            active = state.combine(foregroundSurface) { snapshot, surface ->
                val opened = snapshot.route as? SmsRoute.Thread
                surface == smsSurface(spam) && snapshot.access.read && opened?.id == options.id && opened.spam == spam
            }.stateIn(this, SharingStarted.Eagerly, false),
        )
    }

    private fun <O : Any, T : Any> requestedPages(
        options: (SmsUiState) -> O?,
        query: (O) -> String,
        searchDelay: Long = 250,
        retainInactive: Boolean = true,
        load: suspend CoroutineScope.(O) -> Flow<PagingData<T>>,
    ): StateFlow<SmsPagingPresentation<T>?> = requestedPages(
        requests = state.map { snapshot -> options(snapshot)?.let { it to snapshot.readAccessGeneration } },
        query = query,
        searchDelay = searchDelay,
        retainInactive = retainInactive,
        load = load,
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun <O : Any, T : Any> requestedPages(
        requests: Flow<Pair<O, Long>?>,
        query: (O) -> String,
        searchDelay: Long = 250,
        retainInactive: Boolean,
        load: suspend CoroutineScope.(O) -> Flow<PagingData<T>>,
    ): StateFlow<SmsPagingPresentation<T>?> = state.map { it.access.read }.distinctUntilChanged().flatMapLatest { read ->
        if (!read) flowOf<SmsPagingPresentation<T>?>(null)
        else {
            val activeRequests = if (retainInactive) requests.filter { it != null } else requests
            activeRequests.distinctUntilChanged().flatMapLatest { requested ->
                if (requested == null) flowOf(null)
                else flow<SmsPagingPresentation<T>> {
                    coroutineScope {
                        val (request, accessGeneration) = requested
                        val requestScope = this
                        val pages = flow {
                            if (query(request).isNotBlank()) delay(searchDelay)
                            emitAll(load(requestScope, request))
                        }.cachedIn(this)
                        emit(SmsPagingPresentation(request, accessGeneration, pages))
                        awaitCancellation()
                    }
                }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    init {
        viewModelScope.launch {
            services.inboxDays.collect { day ->
                val request = dailyOpen?.request
                if (request != null && request.day != day) cancelDailyOpen()
            }
        }
        viewModelScope.launch {
            contacts.revision.collect { revision ->
                if (state.value.contactRevision != revision) {
                    mutableState.update { it.copy(contactRevision = revision) }
                }
            }
        }
        viewModelScope.launch { services.roleChanges.collectLatest { refreshAccess() } }
        viewModelScope.launch {
            services.spamSenders.catch { if (it is CancellationException) throw it }.collect { senders ->
                mutableState.update { it.copy(spamSenders = senders) }
            }
        }
        watchThreadReplies()
        watchReadMetadata()
        watchOpenedThread()
        drainThreadReads()
        watchDailyInbox()
        watchInboxUnread()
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
        foreground.value = active
        foregroundSurface.value = if (active) surface else SmsSurface.Other
        if (active) {
            refreshAccess()
        } else {
            cancelDailyOpen()
            (state.value.route as? SmsRoute.Thread)?.takeUnless { it.spam }?.let { saveDraft(it.id, immediate = true) }
            simLoad?.cancel()
            simLoad = null
            notificationStatusLoad?.cancel()
        }
    }

    fun refreshAccess() {
        val old = mutableState.value.access
        val access = services.access.snapshot()
        if (Diagnostics.isEnabled() && (old.held && !access.held || old.read && !access.read ||
                old.canSend && !access.canSend || old.contacts && !access.contacts)) {
            Diagnostics.record(
                DiagnosticKind.PERMISSION_RESULT, DiagnosticComponent.ACCESS,
                stage = DiagnosticStage.PERMISSIONS, result = DiagnosticResult.REVOKED,
            )
        }
        services.updateNotificationAccess(access)
        if (!access.read) dismissClassificationReport()
        if (old.held != access.held || old.read != access.read) {
            cancelDailyOpen()
            clearReadMetadata()
        }
        mutableState.update { current ->
            current.copy(
                access = access,
                readAccessGeneration = current.readAccessGeneration + if (old.read != access.read) 1 else 0,
                openingMessage = current.openingMessage.takeIf { access.read },
                threadPreferencesReady = access.read && current.threadPreferencesReady,
                threadCustomizationOpen = access.read && current.threadCustomizationOpen,
                simsLoaded = !access.sims || old.sims && current.simsLoaded,
                sims = current.sims.takeIf { access.sims }.orEmpty(),
                dailyInbox = current.dailyInbox.takeIf { access.read },
                dailyInboxSection = current.dailyInboxSection.takeIf { access.read },
                inboxUnread = if (access.read) current.inboxUnread else 0,
                folderPicker = current.folderPicker.takeIf { access.read },
                inboxSelection = current.inboxSelection.takeIf { access.read }.orEmpty(),
                inboxDelete = current.inboxDelete.takeIf { access.read && access.held }.orEmpty(),
                threadSelectionMode = current.threadSelectionMode && access.read,
                selectedMessageIds = current.selectedMessageIds.takeIf { access.read }.orEmpty(),
                threadDeleteConfirm = current.threadDeleteConfirm && access.read && access.held,
                threadReplyAllowed = current.threadReplyAllowed.takeIf { access.read },
                threadIncomingSubscriptionId = current.threadIncomingSubscriptionId.takeIf { access.read },
                threadBlocked = current.threadBlocked.takeIf { access.held },
                sendSimOptions = if (access.canSend && access.sims) current.sendSimOptions else emptyList(),
            )
        }
        notificationStatusLoad?.cancel()
        notificationStatusLoad = viewModelScope.launch {
            val enabled = withContext(Dispatchers.IO) { services.notifications.enabled() }
            mutableState.update { it.copy(notificationsEnabled = enabled) }
        }
        if (old.held && !access.held) alert(R.string.sms_role_lost)
        observeSims(access.sims)
        if (pendingRecovery?.isActive != true) {
            pendingRecovery = viewModelScope.launch {
                try {
                    val smsStored = !access.held || services.transport.replayPending()
                    withContext(Dispatchers.IO) { services.notifications.reconcile() }
                    if (!smsStored) alert(R.string.sms_storage_error)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(R.string.sms_storage_error)
                }
            }
        }
        if (state.value.threadBlocked != null) refreshThreadBlock()
    }

    fun openIntent(intent: Intent) {
        val uri = intent.data ?: return
        when {
            intent.action == Intent.ACTION_VIEW && uri.scheme == "persiansms" && uri.authority == "message" -> {
                val parts = uri.pathSegments
                when (parts.firstOrNull()) {
                    "thread" -> parts.getOrNull(1)?.toLongOrNull()?.takeIf { parts.size == 2 && it > 0 }?.let { id ->
                        show(SmsRoute.Thread(id, ""), SmsDraft(), selectHome = true)
                    }
                    "inbox" -> if (parts == listOf("inbox", "0")) show(SmsRoute.Inbox, SmsDraft(), selectHome = true)
                    "unsubscribe" -> if (parts.size == 1) {
                        show(SmsRoute.Inbox, SmsDraft())
                        unsubscribe.onAction(SmsAction.Unsubscribe.Open)
                    }
                }
            }
            intent.action == Intent.ACTION_SENDTO -> {
                val request = SmsComposeRequest.from(intent) ?: return
                show(SmsRoute.Composer(), SmsDraft(address = request.address, body = request.body), selectHome = true)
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
            is SmsAction.PickRecipient -> {
                val origin = state.value
                if (origin.route is SmsRoute.Thread || action.forNewMessage && origin.route != SmsRoute.Inbox) return
                viewModelScope.launch {
                    val number = contacts.pickedNumber(action.uri)
                    if (state.value.draft.key != origin.draft.key) return@launch
                    when {
                        number == null -> alert(R.string.sms_contact_pick_failed)
                        origin.route == SmsRoute.Inbox -> show(SmsRoute.Composer(), SmsDraft(address = number), selectHome = true)
                        else -> edit { it.copy(address = number) }
                    }
                }
            }
            is SmsAction.ConversationPageSettled -> {
                if (state.value.route == action.route) finishConversationTransition()
            }
            SmsAction.Back -> {
                cancelDailyOpen()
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
            SmsAction.DismissNotice -> mutableState.update { it.copy(notice = null) }
            is SmsAction.SurfaceShown -> {
                if (surface != action.surface) {
                    cancelDailyOpen()
                    surface = action.surface
                    foregroundSurface.value = if (foreground.value) surface else SmsSurface.Other
                    if (surface == SmsSurface.Other) finishConversationTransition()
                    clearInboxSelection()
                    if (surface != SmsSurface.Inbox) mutableState.update { it.copy(folderPicker = null, dailyInboxSection = null) }
                }
            }
            is SmsAction.ShowDailyInbox -> {
                cancelDailyOpen()
                mutableState.update {
                    if (it.access.read && it.route == SmsRoute.Inbox) it.copy(dailyInboxSection = action.section) else it
                }
            }
            SmsAction.DismissDailyInbox -> mutableState.update { it.copy(dailyInboxSection = null) }
            is SmsAction.ReportClassification -> reportClassification(action.row, action.archived)
            is SmsAction.IncludeClassificationExcerpt -> {
                val excerpt = if (action.include) reportSource?.body?.let(::sanitizeDiagnosticExcerpt) else null
                mutableState.update { it.copy(classificationReport = it.classificationReport?.copy(excerpt = excerpt)) }
            }
            SmsAction.DismissClassificationReport -> dismissClassificationReport()
            is SmsAction.PickBackupDestination, SmsAction.PickBackupSource -> Unit
            is SmsAction.ExportBackup -> mutableState.update {
                if (it.backupBusy) it else it.copy(backupRequest = SmsBackupRequest(action.uri, action.spamOnly), backupResult = null)
            }
            is SmsAction.ImportBackup -> prepareBackupImport(action.uri)
            is SmsAction.SubmitBackupPassword -> submitBackupPassword(action.password)
            SmsAction.DismissBackupPassword -> mutableState.update { it.copy(backupRequest = null, backupResult = null) }
            SmsAction.CancelBackup -> if (state.value.backupBusy && !state.value.backupStopping) {
                mutableState.update { it.copy(backupStopping = true) }
                backupJob?.cancel()
            }
            is SmsAction.SetSpamSender -> setSpamSender(action)
            is SmsAction.OpenThread -> {
                if (action.dailyRequest != null) openDailyConversation(action, action.dailyRequest) else openConversation(action)
            }
            SmsAction.MarkAllRead -> markAllRead()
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
                saveThreadSetting(thread.id) { services.settings.setThreadCategory(thread.id, cleaned) }
            }
            SmsAction.OpenThreadCustomization -> mutableState.update {
                if (it.route is SmsRoute.Thread && it.access.read && it.threadPreferencesReady) {
                    it.copy(threadCustomizationOpen = true, threadCustomizationFailed = false)
                } else it
            }
            is SmsAction.CloseThreadCustomization -> if (!state.value.threadCustomizationSaving) {
                mutableState.update { it.copy(threadCustomizationOpen = false, threadCustomizationFailed = false) }
                viewModelScope.launch { services.wallpapers.discardDraft(action.draftPhoto) }
            }
            is SmsAction.SaveThreadCustomization -> saveThreadCustomization(action)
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
                        it.route is SmsRoute.Thread -> it.copy(threadQuery = action.query)
                        surface == SmsSurface.Spam -> it.copy(spamQuery = action.query)
                        else -> it.copy(query = action.query)
                    }
                }
            }
            is SmsAction.EditAddress -> edit { it.copy(address = action.address) }
            is SmsAction.EditBody -> edit(whileSending = true) { it.copy(body = action.body) }
            is SmsAction.ApplyInboxFilters -> applyInboxFilters(action.filters)
            is SmsAction.SelectInboxSim -> selectInboxSim(action.id)
            is SmsAction.SelectInboxFolder -> openInboxFolder(action.name, create = false)
            is SmsAction.CreateInboxFolder -> openInboxFolder(action.name, create = true)
            is SmsAction.RenameInboxFolder -> renameInboxFolder(action.name, action.replacement)
            is SmsAction.DeleteInboxFolder -> saveInboxFolder { services.settings.deleteInboxFolder(action.name) }
            is SmsAction.OpenFolderPicker -> {
                cancelDailyOpen()
                mutableState.update {
                    if (!it.access.read || it.folderPicker != null || action.folder !in it.inboxPreferences?.folderNames.orEmpty()) it
                    else it.copy(folderPicker = FolderPicker(action.folder))
                }
            }
            is SmsAction.SearchFolderPicker -> updateFolderPicker { it.copy(query = action.query) }
            is SmsAction.ToggleFolderPickerThread -> updateFolderPicker {
                val selection = if (action.id in it.selected) it.selected - action.id else it.selected + action.id
                it.copy(selected = selection)
            }
            SmsAction.ConfirmFolderPicker -> confirmFolderPicker()
            SmsAction.CloseFolderPicker -> mutableState.update {
                if (it.folderPicker?.saving == true) it else it.copy(folderPicker = null)
            }
            is SmsAction.RemoveThreadFromFolder -> saveInboxFolder {
                services.settings.removeThreadFromFolder(action.folder, action.id)
            }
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
            is SmsAction.ThreadHistoryLoaded -> mutableState.update {
                if (it.openingMessage?.id == action.openingMessageId) it.copy(openingMessage = null) else it
            }
            is SmsAction.ChangeMessageSpam -> changeMessageSpam(action)
            SmsAction.ScanSpamHistory -> changeSpamScan(pause = false)
            SmsAction.RestoreSpamNotices -> restoreSpamNotices()
            is SmsAction.Adaptive -> changeAdaptiveSpam(action)
            SmsAction.PauseSpamHistory -> changeSpamScan(pause = true)
            is SmsAction.Unsubscribe -> unsubscribe.onAction(action)
            is SmsAction.RetryFailedSms -> {
                val current = state.value
                if (current.access.canSend && !current.sending && current.sendSimOptions.isEmpty() &&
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
            SmsAction.RequestRole, SmsAction.RequestInitialAccess,
            SmsAction.OpenPermissionSettings, SmsAction.OpenNotificationSettings, SmsAction.OpenNotificationChannel, is SmsAction.RequestPermission,
            is SmsAction.DialThreadNumber, is SmsAction.OpenThreadContact, is SmsAction.OpenContactPicker -> Unit
        }
    }

    private fun reportClassification(row: SmsMessageRow, archived: Boolean) {
        if (!state.value.access.read || row.delivery != SmsDelivery.Received) return
        dismissClassificationReport()
        reportSource = row
        reportJob = viewModelScope.launch {
            val decision = withContext(Dispatchers.Default) { OfflineMessageClassifier.classifyOrNull(row.body, row.address) }
            if (reportSource === row) {
                mutableState.update { it.copy(classificationReport = ClassificationFeedback(decision, archived)) }
            }
        }
    }

    private fun dismissClassificationReport() {
        reportJob?.cancel()
        reportJob = null
        reportSource = null
        mutableState.update { if (it.classificationReport == null) it else it.copy(classificationReport = null) }
    }

    fun alert(message: Int) {
        mutableState.update { it.copy(notice = message) }
    }

    private fun prepareBackupImport(uri: Uri) {
        runBackup {
            val encrypted = try {
                services.backup.requiresPassword(uri)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                return@runBackup SmsBackupResult(importing = true, messages = 0, failed = true)
            }
            if (encrypted) {
                mutableState.update { it.copy(backupRequest = SmsBackupRequest(uri)) }
                null
            } else services.backup.import(uri, onProgress = ::reportBackupProgress)
        }
    }

    private fun submitBackupPassword(password: CharArray) {
        val request = state.value.backupRequest
        if (request == null || state.value.backupBusy || password.size !in 1..128) {
            password.fill('\u0000')
            return
        }
        runBackup {
            try {
                val spamOnly = request.spamOnly
                val result = if (spamOnly == null) services.backup.import(request.uri, password, ::reportBackupProgress)
                else services.backup.export(request.uri, spamOnly, password, ::reportBackupProgress)
                if (!result.passwordRejected) mutableState.update { it.copy(backupRequest = null) }
                result
            } finally {
                password.fill('\u0000')
            }
        }
    }

    private fun runBackup(operation: suspend () -> SmsBackupResult?) {
        if (state.value.backupBusy) return
        mutableState.update { it.copy(backupBusy = true, backupResult = null, backupProgress = null, backupCancelled = false) }
        backupJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val result = operation()
                mutableState.update { it.copy(backupResult = result) }
            } finally {
                mutableState.update {
                    if (it.backupStopping) {
                        it.copy(
                            backupBusy = false, backupProgress = null, backupStopping = false,
                            backupCancelled = true, backupRequest = null, backupResult = null,
                        )
                    } else it.copy(backupBusy = false, backupProgress = null)
                }
            }
        }
    }

    private fun reportBackupProgress(percent: Int) {
        if (state.value.backupProgress != percent) mutableState.update {
            if (it.backupStopping) it else it.copy(backupProgress = percent)
        }
    }

    private fun setSpamSender(action: SmsAction.SetSpamSender) {
        if (state.value.updatingSpamSender || !state.value.access.read) return
        val thread = state.value.route as? SmsRoute.Thread
        mutableState.update { it.copy(updatingSpamSender = true) }
        viewModelScope.launch {
            try {
                services.setSpamSender(action.address, action.enabled)
                if (thread != null && state.value.route == thread) onAction(SmsAction.Back)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.sms_spam_sender_error)
            } finally {
                mutableState.update { it.copy(updatingSpamSender = false) }
            }
        }
    }

    private fun openConversation(action: SmsAction.OpenThread) {
        show(
            SmsRoute.Thread(
                action.row.threadId, action.row.address, action.row.key.takeIf { action.fromSearch }, action.spam,
                positionRequest = if (action.fromSearch) UUID.randomUUID().toString() else null,
            ),
            SmsDraft(address = action.row.address),
            selectHome = action.dailyRequest != null,
        )
    }

    private data class PendingDailyOpen(val request: DailyInboxRequest, val job: Job)

    private fun cancelDailyOpen() {
        val previous = dailyOpen
        dailyOpen = null
        previous?.job?.cancel()
    }

    private fun canOpenDailyConversation(request: DailyInboxRequest): Boolean {
        val current = state.value
        return foregroundSurface.value == SmsSurface.Inbox && current.route == SmsRoute.Inbox &&
            current.access.read && current.readAccessGeneration == request.accessGeneration &&
            services.inboxDays.value == request.day
    }

    private fun openDailyConversation(action: SmsAction.OpenThread, request: DailyInboxRequest) {
        if (!canOpenDailyConversation(request)) return
        cancelDailyOpen()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val owner = coroutineContext[Job]
            try {
                val row = try {
                    withContext(Dispatchers.IO) { services.dailyConversationRepresentative(action.row, action.spam, request.day) }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    null
                }
                if (dailyOpen?.job !== owner || !canOpenDailyConversation(request)) return@launch
                dailyOpen = null
                if (row == null) alert(R.string.sms_today_unavailable)
                else openConversation(action.copy(row = row, fromSearch = false))
            } finally {
                if (dailyOpen?.job === owner) dailyOpen = null
            }
        }
        dailyOpen = PendingDailyOpen(request, job)
        job.start()
    }

    private fun markAllRead() {
        val snapshot = state.value
        if (!snapshot.access.held || !snapshot.access.read || snapshot.markAllReadRunning) return
        mutableState.update { it.copy(markAllReadRunning = true) }
        viewModelScope.launch {
            try {
                val result = services.markAllRead()
                alert(when {
                    result.unreadRemaining -> R.string.sms_mark_all_read_incomplete
                    result.changed == 0 -> R.string.sms_mark_all_read_empty
                    else -> R.string.sms_mark_all_read_done
                })
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.sms_mark_all_read_incomplete)
            } finally {
                mutableState.update { it.copy(markAllReadRunning = false) }
            }
        }
    }

    private fun finishConversationTransition() {
        if (!conversationTransition.value) return
        conversationTransition.value = false
        readWork.trySend(Unit)
    }

    private fun show(
        route: SmsRoute,
        draft: SmsDraft,
        selectHome: Boolean = false,
        openingMessage: SmsMessageRow? = null,
    ) {
        cancelDailyOpen()
        Diagnostics.record(
            DiagnosticKind.NAVIGATION, DiagnosticComponent.APP,
            stage = when (route) {
                is SmsRoute.Thread -> DiagnosticStage.THREAD
                is SmsRoute.Composer -> DiagnosticStage.COMPOSE
                else -> DiagnosticStage.INBOX
            },
        )
        if (reportSource != null) dismissClassificationReport()
        val current = state.value
        val leaving = (current.route as? SmsRoute.Thread)?.takeUnless { it.spam }
        val entering = (route as? SmsRoute.Thread)?.takeUnless { it.spam }
        if (leaving != null) saveDraft(leaving.id, immediate = true)
        pendingSmsRetry = null
        val saved = entering?.let { threadDrafts[it.id] }
        val restored = if (saved == null) draft else draft.copy(body = saved.body)
        val crossesConversationBoundary = current.route == SmsRoute.Inbox && route is SmsRoute.Thread ||
            current.route is SmsRoute.Thread && route == SmsRoute.Inbox
        if (crossesConversationBoundary) conversationTransition.value = true
        else if (current.route != route) finishConversationTransition()
        mutableState.update {
            val previousThread = (it.route as? SmsRoute.Thread) ?: (it.route as? SmsRoute.Composer)?.parent
            val nextThread = (route as? SmsRoute.Thread) ?: (route as? SmsRoute.Composer)?.parent
            val sameThread = nextThread != null && nextThread == previousThread
            it.copy(
                route = route, draft = restored, sendSimOptions = emptyList(), openingMessage = openingMessage,
                inboxSelection = emptyMap(), inboxDelete = emptyList(),
                folderPicker = null, dailyInboxSection = null,
                threadPreferences = if (nextThread?.id == previousThread?.id) it.threadPreferences else ThreadPreferences(),
                threadPreferencesReady = nextThread != null && nextThread.id == previousThread?.id && it.threadPreferencesReady,
                threadCustomizationOpen = false, threadCustomizationSaving = false, threadCustomizationFailed = false,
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
                openHome = if (selectHome) System.nanoTime() else it.openHome,
                openHomeSpam = if (selectHome) nextThread?.spam == true else it.openHomeSpam,
            )
        }
        if (entering != null && saved == null) {
            viewModelScope.launch {
                try {
                    val stored = services.settings.loadThreadDraft(entering.id)
                    if (state.value.draft.key != restored.key || entering.id in threadDrafts) return@launch
                    if (stored != ThreadDraft()) {
                        threadDrafts[entering.id] = stored
                        mutableState.update { it.copy(draft = it.draft.copy(body = stored.body)) }
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    alert(R.string.settings_read_error)
                }
            }
        }
    }

    private fun observeSims(enabled: Boolean) {
        if (!enabled || !foreground.value) {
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
        if (state.value.inboxPreferences == null) return
        viewModelScope.launch {
            try {
                services.settings.setInboxFilters(filters)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.settings_write_error)
            }
        }
    }

    private fun selectInboxSim(id: Int?) {
        val current = state.value
        if (current.inboxPreferences == null || id != null && current.sims.none { it.id == id && it.slot >= 0 }) return
        viewModelScope.launch {
            try {
                services.settings.setInboxSim(id)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.settings_write_error)
            }
        }
    }

    private fun openInboxFolder(name: String, create: Boolean) {
        val preferences = state.value.inboxPreferences ?: return
        val folder = if (create) name.trim().take(40) else name
        if (create && PersianSearch.normalize(folder).isBlank()) {
            alert(R.string.sms_thread_category_invalid)
            return
        }
        if (!create && folder !in preferences.folderNames) return
        saveInboxFolder { services.settings.openInboxFolder(folder, create) }
    }

    private fun renameInboxFolder(name: String, replacement: String) {
        val cleaned = replacement.trim().take(40)
        if (PersianSearch.normalize(cleaned).isBlank()) {
            alert(R.string.sms_thread_category_invalid)
            return
        }
        saveInboxFolder {
            if (!services.settings.renameInboxFolder(name, cleaned)) alert(R.string.sms_inbox_folder_duplicate)
        }
    }

    private fun saveInboxFolder(change: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                change()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.settings_write_error)
            }
        }
    }

    private fun updateFolderPicker(change: (FolderPicker) -> FolderPicker) {
        mutableState.update { current ->
            val picker = current.folderPicker ?: return@update current
            if (picker.saving || picker.saved) current else current.copy(folderPicker = change(picker).copy(saveFailed = false))
        }
    }

    private fun confirmFolderPicker() {
        val picker = state.value.folderPicker ?: return
        if (picker.saving || picker.saved || picker.selected.isEmpty()) return
        val pending = picker.copy(saving = true, saveFailed = false)
        mutableState.update { it.copy(folderPicker = pending) }
        viewModelScope.launch {
            val saved = try {
                services.settings.addThreadsToFolder(picker.folder, picker.selected)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                false
            }
            mutableState.update {
                if (it.folderPicker != pending) it else it.copy(folderPicker = picker.copy(saved = saved, saveFailed = !saved))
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
        if (operation == InboxOperation.Unread && current.route.parentThread?.id in ids) clearReadMetadata()
        mutableState.update { it.copy(inboxActionRunning = true) }
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    when (operation) {
                        InboxOperation.Read -> services.markInboxThreadsRead(ids)
                        InboxOperation.Unread -> services.markInboxMessagesUnread(
                            targets.map { UnreadSms(it.messageId, it.threadId, it.messageDate) },
                        )
                        InboxOperation.Pin, InboxOperation.Unpin ->
                            services.settings.setThreadsPinned(ids, operation == InboxOperation.Pin)
                        InboxOperation.Mute, InboxOperation.Unmute ->
                            services.settings.setThreadsMuted(ids, operation == InboxOperation.Mute)
                        InboxOperation.MoveToSpam, InboxOperation.NotSpam -> {
                            val spam = operation == InboxOperation.MoveToSpam
                            val applied = Diagnostics.measure(
                                DiagnosticKind.SMS_OPERATION, DiagnosticComponent.CLASSIFIER,
                                if (spam) DiagnosticStage.ARCHIVE else DiagnosticStage.RESTORE,
                                outcome = { if (it) DiagnosticResult.OK else DiagnosticResult.REJECTED },
                            ) { services.changeConversationSpam(ids, spam) }
                            if (!applied) {
                                alert(if (operation == InboxOperation.MoveToSpam) spamContactProtectionMessage() else R.string.sms_spam_sender_active)
                            }
                        }
                        InboxOperation.Block, InboxOperation.Unblock -> {
                            val blocked = operation == InboxOperation.Block
                            for (number in targets.map { requireNotNull(smsDestination(it.address)) }.distinct()) {
                                check(services.blockedNumbers.setBlocked(number, blocked) == blocked)
                            }
                        }
                        InboxOperation.Delete -> {
                            Diagnostics.measure(DiagnosticKind.SMS_OPERATION, DiagnosticComponent.TELEPHONY, DiagnosticStage.DELETE) {
                                services.deleteInboxThreads(ids)
                            }
                            services.forgetRemovedThreads(ids)
                        }
                    }
                    if (operation == InboxOperation.Mute) services.notifications.reconcile(threads = ids)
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
        if (thread != null && next.body != current.draft.body) {
            threadDrafts[thread.id] = ThreadDraft(next.body)
            saveDraft(thread.id)
        }
    }

    private fun saveDraft(id: Long, immediate: Boolean = false) {
        val draft = threadDrafts[id] ?: return
        draftWrites.remove(id)?.cancel()
        draftWrites[id] = viewModelScope.launch {
            if (!immediate) delay(250)
            try {
                services.settings.saveThreadDraft(id, draft)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                alert(R.string.settings_write_error)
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

    private fun saveThreadCustomization(action: SmsAction.SaveThreadCustomization) {
        val current = state.value
        if ((current.route as? SmsRoute.Thread)?.id != action.threadId || !current.access.read ||
            !current.threadCustomizationOpen || current.threadCustomizationSaving
        ) return
        mutableState.update { it.copy(threadCustomizationSaving = true, threadCustomizationFailed = false) }
        viewModelScope.launch {
            val saved = try {
                services.wallpapers.save(action.threadId, action.style, services.settings)
                true
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                false
            }
            mutableState.update {
                if ((it.route as? SmsRoute.Thread)?.id != action.threadId || !it.threadCustomizationSaving) it
                else it.copy(
                    threadPreferences = if (saved) it.threadPreferences.copy(visual = action.style) else it.threadPreferences,
                    threadCustomizationSaving = false, threadCustomizationOpen = !saved, threadCustomizationFailed = !saved,
                )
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
                        if ((current.route as? SmsRoute.Thread)?.id == id) {
                            current.copy(threadPreferences = profile, threadPreferencesReady = true)
                        } else current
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
                    Diagnostics.measure(DiagnosticKind.SMS_OPERATION, DiagnosticComponent.TELEPHONY, DiagnosticStage.DELETE) {
                        services.deleteInboxMessages(thread.id, snapshot.selectedMessageIds)
                    }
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
        if (!snapshot.access.canSend || !snapshot.access.sims || snapshot.sending) return
        if (retry == null && snapshot.draft.body.isBlank()) return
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
                val message = services.transport.send(draft.address, draft.body, sim.id, draft.key)
                if (message.delivery == SmsDelivery.Failed) {
                    if (retry == null) renewDraftKey(snapshot)
                    alert(R.string.sms_send_error)
                } else {
                    finishSmsSend(snapshot, message, retry != null)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Diagnostics.record(DiagnosticKind.SMS_SEND_FAILED, DiagnosticComponent.TRANSPORT, error)
                alert(
                    when (error) {
                        is SmsSimUnavailable -> R.string.sms_sim_required
                        is IllegalArgumentException -> R.string.sms_invalid_message
                        else -> R.string.sms_send_error
                    },
                )
            } finally {
                if (!waitingForSim) pendingSmsRetry = null
                mutableState.update { it.copy(sending = false) }
            }
        }
    }

    private suspend fun finishSmsSend(snapshot: SmsUiState, message: SmsMessageRow, retry: Boolean) {
        if (!retry) clearSubmittedDraft(snapshot)
        val opening = if (retry || (state.value.route as? SmsRoute.Thread)?.id == message.threadId) message else withContext(Dispatchers.Default) {
            message.prepareBody(withLinks = true)
        }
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
                )
            }
            threadSendRefresh.tryEmit(thread.id)
        } else if (!retry) {
            show(
                SmsRoute.Thread(message.threadId, message.address, openingSeek = message.key),
                SmsDraft(address = message.address),
                openingMessage = opening,
            )
        }
    }

    private fun clearSubmittedDraft(snapshot: SmsUiState) {
        val thread = snapshot.route as? SmsRoute.Thread
        val submitted = ThreadDraft(snapshot.draft.body)
        fun matches(current: SmsDraft) =
            current.key == snapshot.draft.key && current.body == submitted.body
        if (thread != null && (threadDrafts[thread.id] == submitted ||
                threadDrafts[thread.id] == null && matches(state.value.draft))
        ) {
            threadDrafts[thread.id] = ThreadDraft()
            saveDraft(thread.id, immediate = true)
        }
        mutableState.update {
            if (matches(it.draft)) it.copy(draft = it.draft.copy(body = "")) else it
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
                val count = Diagnostics.measure(DiagnosticKind.SMS_OPERATION, DiagnosticComponent.HISTORY, DiagnosticStage.RESTORE) {
                    services.classification.restoreTransactionNotices()
                }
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
                    val spam = thread?.spam == false
                    Diagnostics.measure(
                        DiagnosticKind.SMS_OPERATION, DiagnosticComponent.CLASSIFIER,
                        if (spam) DiagnosticStage.ARCHIVE else DiagnosticStage.RESTORE,
                    ) { services.changeMessageSpam(action.threadId, ids, spam) }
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

    private fun watchDailyInbox() = viewModelScope.launch {
        state.map { it.access.read && it.route == SmsRoute.Inbox }
            .distinctUntilChanged()
            .combine(foregroundSurface) { canReadInbox, visible -> canReadInbox && visible == SmsSurface.Inbox }
            .distinctUntilChanged()
            .collectLatest { visible ->
                if (!visible) return@collectLatest
                services.dailyInboxSummary().collect { summary ->
                    mutableState.update { current ->
                        if (!current.access.read || summary.counts == null && current.dailyInbox?.dayStart == summary.dayStart) {
                            current
                        } else {
                            current.copy(dailyInbox = summary)
                        }
                    }
                }
            }
    }

    private fun watchInboxUnread() = viewModelScope.launch {
        state.map { it.access.read && it.route == SmsRoute.Inbox }
            .distinctUntilChanged()
            .combine(foregroundSurface) { canReadInbox, visible ->
                canReadInbox && visible == SmsSurface.Inbox
            }
            .distinctUntilChanged()
            .collectLatest { visible ->
                if (!visible) return@collectLatest
                services.inboxUnreadCounts().collect { unread ->
                    mutableState.update { if (it.access.read) it.copy(inboxUnread = unread) else it }
                }
            }
    }

    private fun watchThreadReplies() = viewModelScope.launch {
        state.map { it.visibleReplyThread() }.distinctUntilChanged()
            .combine(foregroundSurface) { thread, visible -> thread.takeIf { visible == SmsSurface.Inbox } }
            .distinctUntilChanged().collectLatest { threadId ->
                if (threadId == null) return@collectLatest
                coroutineScope {
                    launch {
                        try {
                            val muted = services.settings.isThreadMuted(threadId)
                            mutableState.update {
                                if (it.visibleReplyThread() == threadId) it.copy(threadMuted = muted) else it
                            }
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            alert(R.string.settings_read_error)
                        }
                    }
                    services.threadContextChanges(threadId).conflate().collect {
                        updateThreadReply(threadId)
                    }
                }
            }
    }

    private fun SmsUiState.visibleReplyThread(): Long? =
        (route as? SmsRoute.Thread)?.takeIf { access.read && !it.spam && !threadCustomizationOpen }?.id

    private suspend fun updateThreadReply(threadId: Long) {
        val thread = state.value.route as? SmsRoute.Thread ?: return
        if (thread.id != threadId) return
        try {
            val context = withContext(Dispatchers.IO) { services.threadReplyContext(threadId) }
            val address = thread.address.ifBlank { context?.address.orEmpty() }
            val allowed = smsDestination(address) != null && withContext(Dispatchers.Default) {
                context?.incomingBody?.let(::declaresNoSmsReplies) != true
            }
            mutableState.update { current ->
                val currentThread = current.route as? SmsRoute.Thread
                if (currentThread == null || current.visibleReplyThread() != threadId || currentThread.address != thread.address ||
                    foregroundSurface.value != SmsSurface.Inbox
                ) {
                    current
                } else {
                    current.copy(
                        route = currentThread.copy(address = address),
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
                if (current.visibleReplyThread() == threadId && current.threadReplyAllowed == null) {
                    current.copy(threadReplyAllowed = smsDestination(thread.address) != null)
                } else current
            }
        }
    }

    private fun SmsUiState.readContext(): ReadContext? {
        val thread = route as? SmsRoute.Thread ?: return null
        if (!access.held) return null
        return threadPagingRequest(thread.spam)?.let { ReadContext(it, readAccessGeneration) }
    }

    private fun syncReadContext() {
        val context = state.value.readContext()
        if (readContext != context) {
            readContext = context
            clearReadMetadata()
            readQueue.entries.removeAll { (_, pending) ->
                if (pending.context != context) {
                    pending.keys.clear()
                    pending.context = null
                }
                !pending.scanning && !pending.openRequested && pending.keys.isEmpty()
            }
        }
    }

    private fun clearReadMetadata() {
        readEpoch++
        mutableState.update { if (it.threadReadMetadata == null) it else it.copy(threadReadMetadata = null) }
    }

    private fun watchReadMetadata() = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
        state.map { it.readContext() }.distinctUntilChanged().collectLatest { context ->
            syncReadContext()
            if (context == null) return@collectLatest
            val scope = ReadScope(context.options.id, context.options.spam)
            services.readMetadataChanges(scope.threadId).collect {
                if (state.value.readContext() == context) {
                    clearReadMetadata()
                    val pending = readQueue[scope]
                    if (foreground.value && pending != null && pending.context == context && pending.recheckAttempted()) {
                        readWork.trySend(Unit)
                    }
                }
            }
        }
    }

    private fun watchOpenedThread() = viewModelScope.launch {
        state.combine(foregroundSurface) { snapshot, surface ->
            val thread = snapshot.route as? SmsRoute.Thread
            if (thread != null && surface == smsSurface(thread.spam) && snapshot.access.held && snapshot.access.read) {
                ReadScope(thread.id, thread.spam)
            } else null
        }.distinctUntilChanged().collect { scope ->
            if (scope != null) {
                syncReadContext()
                val pending = readQueue.getOrPut(scope, ::PendingReads)
                for (entry in pending.keys.entries) entry.setValue(ReadAttempt.Ready)
                if (!pending.scanning) pending.openRequested = true
                readWork.trySend(Unit)
            }
        }
    }

    private fun markVisible(action: SmsAction.MessagesVisible) {
        syncReadContext()
        val context = readContext ?: return
        if (foregroundSurface.value != smsSurface(context.options.spam) || context.options != action.scope || action.unread.isEmpty()) return
        val pending = readQueue.getOrPut(ReadScope(context.options.id, context.options.spam), ::PendingReads)
        if (pending.context != context) {
            pending.keys.clear()
            pending.context = context
        }
        val settled = state.value.threadReadMetadata?.settled.orEmpty()
        var added = false
        for (key in action.unread) {
            if (key in settled || key in pending.keys) continue
            if (pending.keys.size >= MAX_SMS_CHANGE_IDS) {
                val parked = pending.keys.entries.firstOrNull { !it.value.ready } ?: break
                pending.keys.remove(parked.key)
            }
            pending.keys[key] = ReadAttempt.Ready
            added = true
        }
        if (added) readWork.trySend(Unit)
    }

    private fun drainThreadReads() = viewModelScope.launch {
        for (signal in readWork) {
            while (true) {
                syncReadContext()
                val access = state.value.access
                if (!access.held || !access.read) {
                    readQueue.clear()
                    break
                }
                if (!foreground.value || conversationTransition.value) break
                val (scope, pending) = readQueue.entries.firstOrNull { (_, work) ->
                    work.openRequested || work.keys.values.any(ReadAttempt::ready)
                } ?: break
                if (pending.openRequested) {
                    pending.openRequested = false
                    pending.scanning = true
                    val epoch = readEpoch
                    val context = readContext
                    val tracked = if (pending.context == context) pending.keys.keys.toSet() else emptySet()
                    try {
                        val result = applyReadOperation { services.markThreadRead(scope.threadId, scope.spam, tracked) }
                        if (result != null && acceptReadResult(context, epoch, result) && pending.context == context) {
                            pending.complete(result)
                        }
                    } finally {
                        pending.scanning = false
                    }
                }
                syncReadContext()
                val context = pending.context
                if (foreground.value && !conversationTransition.value && context != null && context == readContext) {
                    val keys = pending.keys.asSequence().filter { it.value.ready }.map { it.key }.take(100).toList()
                    if (keys.isNotEmpty()) {
                        val epoch = readEpoch
                        val reportFailure = keys.any { pending.keys[it] == ReadAttempt.Ready }
                        for (key in keys) {
                            pending.keys[key] = if (pending.keys[key] == ReadAttempt.Ready) ReadAttempt.Attempted else ReadAttempt.Parked
                        }
                        val result = applyReadOperation(reportFailure) { services.markRead(scope.threadId, keys, scope.spam) }
                        if (result != null && acceptReadResult(context, epoch, result) && pending.context == context) {
                            pending.complete(result)
                        }
                    }
                }
                if (!pending.openRequested && pending.keys.isEmpty() && readQueue[scope] === pending) readQueue.remove(scope)
            }
        }
    }

    private fun acceptReadResult(context: ReadContext?, epoch: Long, result: SmsReadResult): Boolean {
        syncReadContext()
        if (context == null || context != readContext || epoch != readEpoch) return false
        if (result.read.isNotEmpty() || result.unavailable.isNotEmpty()) {
            mutableState.update {
                val previous = it.threadReadMetadata
                val settled = previous?.settled.orEmpty() + result.read + result.unavailable
                it.copy(threadReadMetadata = ThreadReadMetadata(
                    context.options, if (settled.size <= MAX_SMS_CHANGE_IDS) settled
                    else settled.drop(settled.size - MAX_SMS_CHANGE_IDS).toSet(),
                ))
            }
        }
        return true
    }

    private suspend fun applyReadOperation(
        reportFailure: Boolean = true,
        operation: suspend () -> SmsReadResult,
    ): SmsReadResult? =
        try {
            withContext(Dispatchers.IO) { operation() }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            if (reportFailure) alert(R.string.sms_read_error)
            null
        }

    private data class ReadScope(val threadId: Long, val spam: Boolean)
    private data class ReadContext(val options: ThreadOptions, val accessGeneration: Long)

    private enum class ReadAttempt(val ready: Boolean) {
        Ready(true), Attempted(false), Recheck(true), Parked(false),
    }

    private class PendingReads {
        val keys = LinkedHashMap<SmsKey, ReadAttempt>()
        var context: ReadContext? = null
        var openRequested = false
        var scanning = false

        fun recheckAttempted(): Boolean {
            var pending = false
            for (entry in keys.entries) {
                if (entry.value == ReadAttempt.Attempted) {
                    entry.setValue(ReadAttempt.Recheck)
                    pending = true
                }
            }
            return pending
        }

        fun complete(result: SmsReadResult) {
            keys.keys.removeAll(result.read)
            keys.keys.removeAll(result.unavailable)
        }
    }

}

internal data class SmsPagingPresentation<T : Any>(
    val request: Any,
    val accessGeneration: Long,
    val pages: Flow<PagingData<T>>,
)

internal data class InboxOptions(
    val spam: Boolean,
    val query: String,
    val contactsRevision: Long?,
    val filters: InboxFilters,
    val pinned: Set<Long>,
    val startRequest: Int,
    val individual: Boolean,
    val folder: String?,
    val folderThreads: Set<Long>?,
)

internal data class ThreadReadMetadata(val request: ThreadOptions, val settled: Set<SmsKey>)

internal data class ThreadOptions(
    val id: Long,
    val spam: Boolean,
    val query: String,
    val contactsRevision: Long?,
    val initialKey: SmsKey?,
)

internal data class FolderPickerOptions(val query: String, val contactsRevision: Long?, val members: Set<Long>)

internal fun SmsUiState.inboxPagingRequest(spam: Boolean): InboxOptions? {
    val preferences = inboxPreferences?.takeIf { access.read && inboxPagingReady } ?: return null
    val folder = inboxFolder.takeUnless { spam }
    val query = pagingSearchQuery(if (spam) spamQuery else this.query)
    return InboxOptions(
        spam, query, contactRevision.takeIf { access.contacts && query.isNotBlank() },
        inboxFilters, preferences.pinned, if (spam) spamStartRequest else inboxStartRequest,
        spam && spamByMessage, folder, folder?.let { preferences.threadsByFolder[it].orEmpty() },
    )
}

internal fun SmsUiState.threadPagingRequest(spam: Boolean): ThreadOptions? {
    val thread = route.parentThread?.takeIf { access.read && it.spam == spam } ?: return null
    val query = pagingSearchQuery(threadQuery)
    return ThreadOptions(
        thread.id, spam, query, contactRevision.takeIf { access.contacts && query.isNotBlank() },
        (thread.searchMatch ?: thread.openingSeek).takeIf { query.isBlank() },
    )
}

internal fun SmsUiState.folderPagingRequest(): FolderPickerOptions? {
    val picker = folderPicker?.takeIf { access.read } ?: return null
    val preferences = inboxPreferences ?: return null
    val query = pagingSearchQuery(picker.query)
    return FolderPickerOptions(
        query, contactRevision.takeIf { access.contacts && query.isNotBlank() },
        preferences.threadsByFolder[picker.folder].orEmpty(),
    )
}

private fun smsSurface(spam: Boolean): SmsSurface = if (spam) SmsSurface.Spam else SmsSurface.Inbox

private val SmsRoute.parentThread: SmsRoute.Thread?
    get() = when (this) {
        is SmsRoute.Thread -> this
        is SmsRoute.Composer -> parent
        SmsRoute.Inbox -> null
    }

internal fun pagingSearchQuery(query: String): String {
    if (query.isBlank()) return ""
    return java.text.Normalizer.normalize(query.trim(), java.text.Normalizer.Form.NFKC).lowercase(java.util.Locale.ROOT)
}
