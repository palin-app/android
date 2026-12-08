package org.persiansms.app.feature.sms.inbox

import org.persiansms.app.feature.sms.isLoadingFirstPage

import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import org.persiansms.app.R
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.sms.HistoryScanProgress
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.CenterLastItem
import org.persiansms.app.design.EmptyState
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.ErrorRow
import org.persiansms.app.feature.sms.InboxSelectionToolbar
import org.persiansms.app.feature.sms.InboxTarget
import org.persiansms.app.feature.sms.LocalInboxPresentationActive
import org.persiansms.app.feature.sms.SmsAccessPanel
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsDateContext
import org.persiansms.app.feature.sms.SmsIconButton
import org.persiansms.app.feature.sms.SmsTextCache
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.SpamToolsPage
import org.persiansms.app.feature.sms.SpamToolsSheet
import org.persiansms.app.feature.sms.contactFor
import org.persiansms.app.feature.sms.conversationBubbleColors
import org.persiansms.app.feature.sms.duplicateRowIndices
import org.persiansms.app.feature.sms.icon
import org.persiansms.app.feature.sms.label
import org.persiansms.app.feature.sms.pagingBoundary
import org.persiansms.app.feature.sms.rememberMessageTimeLabel
import org.persiansms.app.feature.sms.rememberSmsDayLabels
import org.persiansms.app.feature.sms.title
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsSim
import java.text.NumberFormat
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ConversationList(
    current: State<SmsUiState>,
    conversations: LazyPagingItems<SmsConversation>,
    contacts: SmsContacts?,
    onOpenSettings: () -> Unit,
    listState: LazyListState,
    textCache: SmsTextCache,
    dateContext: SmsDateContext,
    waitingForSearch: Boolean,
    spam: Boolean,
    individual: Boolean,
    query: String,
    textScale: Float,
    spamScan: Flow<HistoryScanProgress?>,
    adaptiveSpam: Flow<AdaptiveSpamState?>,
    bottomOverlay: (() -> Dp)?,
    showEmpty: Boolean,
    showCompose: Boolean,
    searchFocused: MutableState<Boolean>,
    inboxScope: String,
    restoringAnchor: Boolean,
    onAction: (SmsAction) -> Unit,
) {
    val rows by remember(current, spam) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            val state = current.value
            InboxListState(
                state.access.read, state.access.contacts, state.access.canSend, state.access.held, state.contactRevision,
                state.inboxSelection.isNotEmpty(), state.inboxPreferences?.muted.orEmpty(), state.inboxBlocked,
                !state.threadActionRunning, !state.inboxActionRunning, state.inboxFolder.takeUnless { spam || state.contactsTab }, state.inboxFilters(spam),
            )
        }
    }
    val active = LocalInboxPresentationActive.current?.value != false
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var spamToolsPage by rememberSaveable { mutableStateOf<SpamToolsPage?>(null) }
    val searching = searchOpen || query.isNotEmpty()
    val keyboard = LocalSoftwareKeyboardController.current
    val closeSearch = {
        keyboard?.hide()
        searchOpen = false
        onAction(SmsAction.Search(""))
    }
    val selecting = rows.selecting
    val inboxSelection by remember(current) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) { current.value.inboxSelection }
    }
    val access by remember(current) { derivedStateOf { current.value.access } }
    val dailyCounts by remember(current) { derivedStateOf { current.value.dailyInbox?.counts } }
    val controls by remember(current, spam) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            val state = current.value
            val preferences = state.inboxPreferences
            InboxControlsState(
                state.inboxFilters(spam), state.inboxFolder, state.sims, preferences?.folderNames.orEmpty(), preferences != null,
                state.spamByMessage, state.inboxSelection, preferences?.pinned.orEmpty(), preferences?.muted.orEmpty(),
                state.inboxActionRunning, state.access.held, state.markAllReadRunning,
                state.contactsTab,
            )
        }
    }
    val toolbarPinned by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            layout.visibleItemsInfo.any { it.key == "inbox-controls" && it.offset <= layout.viewportStartOffset }
        }
    }
    val tabs = rememberInboxTabNavigation(controls)
    val swipeEnabled = !spam && active && rows.read && !selecting && !searching &&
        controls.foldersEnabled && !controls.inboxActionRunning
    val direction = LocalLayoutDirection.current
    val dispatch by rememberUpdatedState(onAction)
    val swipeTabs = if (swipeEnabled) Modifier.pointerInput(tabs, direction) {
        var drag = 0f
        detectHorizontalDragGestures(
            onDragStart = { drag = 0f },
            onDragEnd = {
                if (abs(drag) >= maxOf(44.dp.toPx(), size.width * 0.14f)) {
                    val towardNext = if (direction == LayoutDirection.Rtl) drag > 0 else drag < 0
                    val target = tabs.selectedIndex + if (towardNext) 1 else -1
                    tabs.actionAt(target)?.let(dispatch)
                }
            },
            onHorizontalDrag = { _, amount -> drag += amount },
        )
    } else Modifier
    BackHandler(active && searching && !selecting, onBack = closeSearch)
    BackHandler(active && selecting) { onAction(SmsAction.ClearInboxSelection) }

    val dayLabels = rememberSmsDayLabels(dateContext)
    val numberLocale = LocalAppLocale.current
    val badgeLabel = remember(numberLocale) {
        val numbers = NumberFormat.getIntegerInstance(numberLocale)
        val labels = LruCache<Int, String>(32)
        val format: (Int) -> String = { count -> labels[count] ?: numbers.format(count).also { labels.put(count, it) } }
        format
    }
    val timeLabel = if (individual) rememberMessageTimeLabel(dateContext.zone) else null
    val archiveBubble = if (individual) conversationBubbleColors(defaultArchiveMessageStyle, incoming = true) else null
    val page = conversations.itemSnapshotList
    val visibleIndices = remember(page.items) {
        val duplicates = duplicateRowIndices(page.items, SmsConversation::listId)
        if (duplicates.isEmpty()) null else page.indices.filterNot(duplicates::contains)
    }
    val lastVisibleIndex = (visibleIndices?.size ?: page.size) - 1
    var positionedScope by rememberSaveable { mutableStateOf(inboxScope) }
    LaunchedEffect(active, inboxScope) {
        if (active && positionedScope != inboxScope) {
            listState.requestScrollToItem(0)
            positionedScope = inboxScope
        }
    }
    var animateItems by remember(active, inboxScope) { mutableStateOf(false) }
    val anchorReady = !restoringAnchor && positionedScope == inboxScope
    val initialLayout = remember(active, inboxScope, anchorReady) { CompletableDeferred<Unit>() }
    val observeLayout = active && !animateItems && anchorReady && rows.read &&
        (page.isNotEmpty() || showEmpty)
    LaunchedEffect(initialLayout, observeLayout) {
        if (observeLayout) {
            initialLayout.await()
            animateItems = true
        }
    }
    val layoutFeedback = if (observeLayout) Modifier.onPlaced { initialLayout.complete(Unit) } else Modifier

    val mutedThreads = rows.muted
    val blockedThread = rows.blocked
    val contactsAllowed = rows.contacts
    val contactsRevision = rows.contactRevision
    val restoreEnabled = rows.restoreEnabled
    val actionsEnabled = rows.actionsEnabled
    val hasRole = rows.role
    val folder = rows.folder
    val bottomPadding = if (rows.read && !selecting && (!showEmpty || showCompose)) 88.dp else Space.medium
    val listPadding = remember(bottomOverlay, bottomPadding) { BottomPadding { (bottomOverlay?.invoke() ?: 0.dp) + bottomPadding } }
    val styles = conversationRowStyles(spam)
    val placement = remember { spring<IntOffset>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow) }
    val fadeOut = remember { tween<Float>(AppMotion.feedbackMillis, easing = AppMotion.standard) }
    LazyColumn(
        modifier = Modifier.fillMaxSize().then(swipeTabs).then(layoutFeedback),
        state = listState,
        userScrollEnabled = active,
        contentPadding = listPadding,
        verticalArrangement = if (showEmpty) CenterLastItem() else Arrangement.Top,
    ) {
        item(key = "inbox-heading", contentType = "heading") {
            Column(
                Modifier.fillMaxWidth().padding(
                    top = if (spam) 0.dp else Space.small,
                    bottom = if (spam || !rows.read) Space.medium else 0.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (!spam) {
                    if (!rows.read) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            SmsIconButton(R.drawable.ic_settings, R.string.tab_settings, onOpenSettings)
                        }
                    }
                    DailyInboxCards(dailyCounts, enabled = rows.read && !selecting) {
                        onAction(SmsAction.ShowDailyInbox(it))
                    }
                }
                if (!rows.read || !spam && (!rows.canSend || access.missingSmsPermissions().isNotEmpty())) {
                    SmsAccessPanel(access, onAction)
                }
            }
        }
        if (rows.read) {
            stickyHeader(key = "inbox-controls", contentType = "controls") {
                AnimatedPage(selecting, Modifier.fillMaxWidth()) { selectionMode ->
                    if (selectionMode) {
                        InboxSelectionToolbar(controls, spam, toolbarPinned, onAction)
                    } else {
                        InboxToolbar(
                            state = controls,
                            tabs = tabs,
                            listState = listState,
                            updatingResults = active && (waitingForSearch || conversations.isLoadingFirstPage()),
                            spam = spam,
                            floating = !spam && toolbarPinned,
                            onMenu = { if (spam) spamToolsPage = SpamToolsPage.Menu else onOpenSettings() },
                            searching = searching,
                            query = query,
                            focusSearch = searchOpen,
                            searchFocused = searchFocused,
                            onSearch = { if (searching) closeSearch() else searchOpen = true },
                            onAction = onAction,
                        )
                    }
                }
            }
        }
        when {
            rows.read && conversations.itemCount == 0 && conversations.loadState.refresh is LoadState.Error ->
                item("inbox-error", "error") { ErrorRow(conversations::retry) }
            rows.read && conversations.itemCount == 0 && (waitingForSearch || conversations.isLoadingFirstPage()) -> {
                if (!searching) item("inbox-loading", "loading") {
                    InlineLoadingProgress(loading = active, modifier = Modifier.padding(vertical = Space.tiny), delayMillis = INBOX_LOADING_DELAY_MILLIS)
                }
            }
            showEmpty -> item(key = "inbox-empty", contentType = "empty") {
                when {
                    query.isNotBlank() -> EmptyState(
                        icon = R.drawable.ic_search,
                        title = stringResource(R.string.sms_no_matches),
                        description = stringResource(R.string.sms_search_hint),
                        actionLabel = R.string.sms_close_search,
                        onAction = closeSearch,
                    )
                    rows.filters.hasRestrictions -> EmptyState(
                        icon = R.drawable.ic_filter,
                        title = stringResource(R.string.sms_inbox_filters_empty),
                        actionLabel = R.string.sms_inbox_reset_filters,
                        onAction = { onAction(SmsAction.ApplyInboxFilters(InboxFilters())) },
                    )
                    folder != null -> EmptyState(
                        icon = R.drawable.ic_thread_category,
                        title = stringResource(R.string.sms_folder_empty_title),
                        description = stringResource(R.string.sms_folder_empty_body),
                        actionLabel = R.string.sms_folder_add_conversations,
                        onAction = { onAction(SmsAction.OpenFolderPicker(folder)) },
                    )
                    spam -> EmptyState(
                        icon = R.drawable.ic_spam,
                        title = stringResource(R.string.spam_empty_title),
                        description = stringResource(R.string.spam_empty_body),
                    )
                    else -> EmptyState(
                        icon = R.drawable.ic_inbox,
                        title = stringResource(R.string.inbox_empty_title),
                        description = stringResource(R.string.inbox_empty_body),
                        actionLabel = R.string.sms_new,
                        onAction = if (rows.canSend && !selecting) ({ onAction(SmsAction.Write) }) else null,
                    )
                }
            }
            rows.read && conversations.itemCount == 0 -> Unit
            rows.read -> {
                pagingBoundary(conversations, newer = true)
                items(
                    lastVisibleIndex + 1,
                    key = { index -> page[visibleIndices?.get(index) ?: index]?.listId ?: "inbox-placeholder-$index" },
                    contentType = { index -> page[visibleIndices?.get(index) ?: index]?.let { if (it.individual) "message" else "conversation" } },
                ) { index ->
                    val sourceIndex = visibleIndices?.get(index) ?: index
                    val conversation = if (active && conversations.itemSnapshotList === page) {
                        if (index == lastVisibleIndex && sourceIndex < page.lastIndex) {
                            conversations[page.lastIndex]
                        }
                        conversations[sourceIndex]
                    } else page[sourceIndex]
                    if (conversation == null) return@items
                    val itemMotion = if (animateItems && anchorReady) {
                        Modifier.animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = fadeOut)
                    } else Modifier
                    val message = conversation.latest
                    val contact = contactFor(
                        message.address, contacts, contactsAllowed, contactsRevision,
                        if (conversation.individual) 32.dp else if (spam) Space.extraLarge else 44.dp,
                    )
                    val timestamp = message.date
                    val previous = if (index == 0) null else page[visibleIndices?.get(index - 1) ?: (index - 1)]
                    if (conversation.individual) {
                        val previousDate = previous?.takeIf { it.individual }?.latest?.let { it.archivedAt ?: it.date }
                        val archiveDate = message.archivedAt ?: timestamp
                        val day = remember(dayLabels, archiveDate) { dayLabels.day(archiveDate) }
                        val startsDay = previousDate == null || day != remember(dayLabels, previousDate) {
                            dayLabels.day(previousDate)
                        }
                        Column(itemMotion) {
                            if (startsDay) {
                                Text(
                                    remember(day, dayLabels) { dayLabels.label(day) },
                                    modifier = Modifier.fillMaxWidth().padding(vertical = Space.compact).semantics { heading() },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            SpamMessageListRow(
                                message, contact, checkNotNull(timeLabel), checkNotNull(archiveBubble), textScale, textCache, restoreEnabled, onAction,
                            )
                        }
                        return@items
                    }
                    val next = if (index == lastVisibleIndex) null else page[visibleIndices?.get(index + 1) ?: (index + 1)]
                    val sectionGap = previous != null && previous.pinned != conversation.pinned
                    val startsSection = sectionGap || index == 0 && conversations.loadState.prepend.endOfPaginationReached
                    val endsSection = if (next != null) {
                        next.pinned != conversation.pinned
                    } else {
                        index == lastVisibleIndex && conversations.loadState.append.endOfPaginationReached
                    }
                    ConversationRow(
                        conversation = conversation,
                        contact = contact,
                        textCache = textCache,
                        date = remember(timestamp, dayLabels) { dayLabels.label(dayLabels.day(timestamp)) },
                        startsSection = startsSection,
                        endsSection = endsSection,
                        sectionGap = sectionGap,
                        selecting = selecting,
                        checked = selecting && message.threadId in inboxSelection,
                        muted = message.threadId in mutedThreads,
                        blocked = blockedThread?.takeIf { it.first == message.threadId }?.second,
                        folder = conversation.folder.takeIf { it == folder },
                        actionsEnabled = actionsEnabled,
                        hasRole = hasRole,
                        badgeLabel = badgeLabel,
                        styles = styles,
                        spam = spam,
                        onAction = onAction,
                        modifier = itemMotion,
                    )
                }
                pagingBoundary(conversations, newer = false)
                if (conversations.loadState.append is LoadState.Loading) {
                    item("inbox-older-loading", "loading") { InlineLoadingProgress(loading = active, delayMillis = INBOX_LOADING_DELAY_MILLIS) }
                }
            }
        }
    }
    if (spam && active) {
        InboxSpamTools(current, spamToolsPage, { spamToolsPage = it }, spamScan, adaptiveSpam, onAction)
    }
}

@Composable
private fun InboxSpamTools(
    current: State<SmsUiState>,
    spamToolsPage: SpamToolsPage?,
    setToolsPage: (SpamToolsPage?) -> Unit,
    spamScan: Flow<HistoryScanProgress?>,
    adaptiveSpam: Flow<AdaptiveSpamState?>,
    onAction: (SmsAction) -> Unit,
) {
    val state = current.value
    if (state.access.read || state.unsubscribe.open) {
        LaunchedEffect(state.unsubscribe.open) {
            if (state.unsubscribe.open && spamToolsPage != SpamToolsPage.Unsubscribe) setToolsPage(null)
        }
        val page = spamToolsPage ?: SpamToolsPage.Unsubscribe.takeIf { state.unsubscribe.open }
        if (page != null) {
            SpamToolsSheet(
                page, state, spamScan, adaptiveSpam,
                onNavigate = setToolsPage,
                unsubscribeFromTools = spamToolsPage == SpamToolsPage.Unsubscribe,
                onAction = onAction,
            )
        }
    }
}

private data class InboxListState(
    val read: Boolean,
    val contacts: Boolean,
    val canSend: Boolean,
    val role: Boolean,
    val contactRevision: Long,
    val selecting: Boolean,
    val muted: Set<Long>,
    val blocked: Pair<Long, Boolean>?,
    val restoreEnabled: Boolean,
    val actionsEnabled: Boolean,
    val folder: String?,
    val filters: InboxFilters,
)

internal data class InboxControlsState(
    val inboxFilters: InboxFilters,
    val inboxFolder: String?,
    val sims: List<SmsSim>,
    val folderNames: List<String>,
    val foldersEnabled: Boolean,
    val spamByMessage: Boolean,
    val inboxSelection: Map<Long, InboxTarget>,
    val pinned: Set<Long>,
    val muted: Set<Long>,
    val inboxActionRunning: Boolean,
    val hasRole: Boolean,
    val markAllReadRunning: Boolean,
    val contactsTab: Boolean,
)

internal const val INBOX_LOADING_DELAY_MILLIS = 700L

internal class BottomPadding(
    other: PaddingValues = PaddingValues(),
    private val bottom: () -> Dp,
) : PaddingValues by other {
    override fun calculateBottomPadding(): Dp = bottom()
}
