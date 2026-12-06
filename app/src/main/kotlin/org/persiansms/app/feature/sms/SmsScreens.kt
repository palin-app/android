package org.persiansms.app.feature.sms

import android.content.ClipboardManager
import android.icu.text.DateFormat as LocalizedDateFormat
import android.icu.text.SimpleDateFormat
import android.icu.util.TimeZone
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.VectorConverter
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.State
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.BuildConfig
import org.persiansms.app.diagnostics.performance.PerfList
import org.persiansms.app.diagnostics.performance.perfRecordingEnabled
import org.persiansms.app.diagnostics.performance.perfUi
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.AppIconButton
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.CenterLastItem
import org.persiansms.app.design.EmptyState
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.LocalAppDateLocale
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.Space
import org.persiansms.app.design.unreadBadgeColor
import org.persiansms.app.design.lightFloatingShadow
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.UnicodeTextField
import org.persiansms.app.design.glassSurface
import org.persiansms.app.design.vazirmatn
import org.persiansms.app.design.pressFeedback
import org.persiansms.app.sms.DailyInboxCounts
import org.persiansms.app.sms.SmsAccess
import org.persiansms.app.sms.SmsContact
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsSim
import java.text.NumberFormat
import java.util.Date

internal class SmsInboxPresentation(
    val content: @Composable () -> Unit,
    val park: @Composable () -> Unit,
)

@Composable
internal fun rememberSmsInboxPresentation(
    state: SmsUiState,
    contacts: SmsContacts?,
    textCache: SmsTextCache,
    conversations: LazyPagingItems<SmsConversation>,
    messages: LazyPagingItems<SmsMessageRow>,
    onOpenSettings: () -> Unit,
    defaultTextScale: Float,
    onAction: (SmsAction) -> Unit,
    spam: Boolean = false,
    spamScan: Flow<SmsScan?> = emptyFlow(),
    adaptiveSpam: Flow<AdaptiveSpamState?> = emptyFlow(),
    bottomOverlay: (() -> Dp)? = null,
    folderPickerItems: LazyPagingItems<SmsConversation>? = null,
    globalStyle: ConversationStyle = ConversationStyle(),
    active: Boolean = true,
    threadRequest: ThreadOptions? = state.threadPagingRequest(spam),
): SmsInboxPresentation {
    val route = state.route.takeIf {
        when (it) {
            is SmsRoute.Thread -> it.spam == spam
            else -> !spam
        }
    } ?: SmsRoute.Inbox
    val query = if (spam) state.spamQuery else state.query
    val pagingQuery = remember(query) { pagingSearchQuery(query) }
    val individual = spam && state.spamByMessage
    val folder = state.inboxFolder.takeUnless { spam }
    val inboxScroll = key(state.readAccessGeneration) { rememberLazyListState() }
    val startRequest = if (spam) state.spamStartRequest else state.inboxStartRequest
    var returnPosition by remember(conversations, state.readAccessGeneration, pagingQuery, state.inboxFilters, startRequest, individual, folder) {
        mutableStateOf<ConversationScrollPosition?>(null)
    }
    val destinationState = key(state.readAccessGeneration) { rememberSaveableStateHolder() }
    val inboxScope = remember(state.inboxFilters, pagingQuery, startRequest, individual, folder) {
        "${state.inboxFilters}:$pagingQuery:$startRequest:$individual:$folder"
    }
    val dateContext = rememberSmsDateContext()
    val inboxVisible = active && route == SmsRoute.Inbox
    val inboxActive = rememberUpdatedState(inboxVisible)
    val searchFocused = remember(spam, state.readAccessGeneration) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val waitingForSearch = state.access.read && (
        !state.inboxPagingReady ||
            query.isNotBlank() && conversations.isLoadingFirstPage()
        )
    val showEmpty = state.access.read && !waitingForSearch && conversations.itemCount == 0 &&
        conversations.loadState.refresh is LoadState.NotLoading &&
        (folder == null || query.isNotBlank() || state.inboxFilters.hasRestrictions ||
            conversations.loadState.append.endOfPaginationReached)
    val hasInlineAction = showEmpty && query.isBlank() && !state.inboxFilters.hasRestrictions
    val showCompose = !spam && !hasInlineAction && state.access.canSend && state.inboxSelection.isEmpty()
    val stateHolder = rememberUpdatedState(state)
    val listContent: @Composable () -> Unit = {
        CompositionLocalProvider(LocalInboxPresentationActive provides inboxActive) {
            SmsListTextMeasurement {
                ConversationList(
                    stateHolder, conversations, contacts, onOpenSettings, inboxScroll, textCache, dateContext, waitingForSearch, spam, individual, query, defaultTextScale,
                    spamScan, adaptiveSpam, bottomOverlay, showEmpty, showCompose, searchFocused, inboxScope, returnPosition != null,
                ) { action ->
                    if (inboxActive.value) {
                        if (action is SmsAction.OpenThread) {
                            if (searchFocused.value) focusManager.clearFocus()
                            val index = inboxScroll.firstVisibleItemIndex
                            val anchor = inboxScroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key as? Long
                            returnPosition = anchor?.let {
                                ConversationScrollPosition(it, inboxScroll.firstVisibleItemScrollOffset, java.lang.ref.WeakReference(conversations.itemSnapshotList))
                            }
                        }
                        onAction(action)
                    }
                }
            }
        }
    }
    val currentList = rememberUpdatedState(listContent)
    val retainedList = remember(spam, state.readAccessGeneration) {
        val owner = if (spam) "archive-list" else "inbox-list"
        movableContentOf { destinationState.SaveableStateProvider(owner) { currentList.value() } }
    }
    var hasShownList by remember(spam, state.readAccessGeneration) { mutableStateOf(false) }
    if (inboxVisible && !hasShownList) SideEffect { hasShownList = true }
    LaunchedEffect(active) {
        if (!active && hasShownList) {
            returnPosition = null
            inboxScroll.requestScrollToItem(0)
            if (conversations.itemCount > 0 && !conversations.loadState.prepend.endOfPaginationReached) {
                onAction(SmsAction.JumpToConversationStart(spam))
            }
        }
    }
    val content: @Composable () -> Unit = {
        if (active) destinationState.SaveableStateProvider(if (spam) "archive-page" else "inbox-page") {
            val threadId = when (route) {
                is SmsRoute.Thread -> route.id
                is SmsRoute.Composer -> route.parent?.id
                else -> null
            }
            val threadStates = rememberSaveableStateHolder()
            var lastThreadId by rememberSaveable { mutableStateOf<Long?>(null) }
            var lastThreadQuery by rememberSaveable { mutableStateOf("") }
            val activeThreadQuery = remember(state.threadQuery) { pagingSearchQuery(state.threadQuery) }
            val scrollQuery = if (threadId == null) lastThreadQuery else activeThreadQuery
            if (threadId != null) SideEffect {
                if (lastThreadId != threadId) {
                    lastThreadId?.let(threadStates::removeState)
                    lastThreadId = threadId
                }
                if (lastThreadQuery != activeThreadQuery) lastThreadQuery = activeThreadQuery
            }
            val threadScroll = key(threadId ?: lastThreadId) {
                val scroll = rememberLazyListState()
                ResetListOnChange(scroll, scrollQuery)
                scroll
            }
            BackHandler(route != SmsRoute.Inbox) { onAction(SmsAction.Back) }
            AnimatedPage(
                page = route,
                modifier = Modifier.fillMaxSize(),
                contentKey = { if (it is SmsRoute.Thread) it.id else it::class },
                direction = { from, to -> to.motionDepth.compareTo(from.motionDepth) },
            ) { visibleRoute ->
                when (visibleRoute) {
                    SmsRoute.Inbox -> Box(Modifier.fillMaxSize()) {
                        val scope = rememberCoroutineScope()
                        LaunchedEffect(returnPosition, waitingForSearch, conversations) {
                            val position = returnPosition ?: return@LaunchedEffect
                            if (waitingForSearch) return@LaunchedEffect
                            if (conversations.itemSnapshotList !== position.page.get()) {
                                val index = snapshotFlow {
                                    if (conversations.loadState.refresh is LoadState.Loading) null
                                    else {
                                        val seen = androidx.collection.MutableLongSet()
                                        val rows = conversations.itemSnapshotList.items
                                        var index = -1
                                        for (row in rows) {
                                            if (row.listId == position.id) {
                                                index = seen.size
                                                break
                                            }
                                            seen.add(row.listId)
                                        }
                                        index
                                    }
                                }.filterNotNull().first()
                                if (index >= 0) {
                                    val retryRows = (if (conversations.loadState.refresh is LoadState.Error) 1 else 0) +
                                        (if (conversations.loadState.prepend is LoadState.Error) 1 else 0)
                                    inboxScroll.requestScrollToItem(index + 2 + retryRows, position.offset)
                                }
                            }
                            returnPosition = null
                        }
                        retainedList()
                        if (!spam && folderPickerItems != null) {
                            state.folderPicker?.let { picker ->
                                FolderConversationPicker(
                                    picker, folderPickerItems, contacts, state.access.contacts,
                                    state.contactRevision, state.inboxPreferences?.categories.orEmpty(), onAction,
                                )
                            }
                        }
                        val scrolled by remember(inboxScroll) {
                            derivedStateOf { inboxScroll.firstVisibleItemIndex > 0 || inboxScroll.firstVisibleItemScrollOffset > 0 }
                        }
                        val hasEarlierPages = !conversations.loadState.prepend.endOfPaginationReached
                        val showJump = state.access.read && conversations.itemCount > 0 && !waitingForSearch &&
                            state.inboxSelection.isEmpty() && (scrolled || hasEarlierPages)
                        val composeSize = 56.dp
                        val actionsBottom = remember(bottomOverlay) { { bottomOverlay?.let { it() - 14.dp } ?: Space.tiny } }
                        val jumpPadding = remember(actionsBottom) { BottomPadding(bottom = actionsBottom) }
                        AnimatedVisibility(
                            visible = showJump,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(jumpPadding),
                            enter = AppMotion.controlEnter,
                            exit = AppMotion.controlExit,
                        ) {
                            val interactions = remember { MutableInteractionSource() }
                            val colors = MaterialTheme.colorScheme
                            val dark = LocalAppDarkTheme.current
                            val surface = if (dark) {
                                Modifier.glassSurface(CircleShape, colors.surfaceContainerHigh)
                            } else {
                                Modifier.lightFloatingShadow()
                            }
                            IconButton(
                                onClick = {
                                    if (showJump) {
                                        returnPosition = null
                                        if (hasEarlierPages) {
                                            inboxScroll.requestScrollToItem(0)
                                            onAction(SmsAction.JumpToConversationStart(spam))
                                        } else {
                                            scope.launch { inboxScroll.animateScrollToItem(0) }
                                        }
                                    }
                                },
                                modifier = Modifier.size(composeSize).then(
                                    if (showJump) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() },
                                ),
                                enabled = showJump,
                                interactionSource = interactions,
                            ) {
                                Box(
                                    Modifier.size(36.dp).then(surface).background(
                                        if (dark) Color.Transparent else colors.surfaceContainerLowest, CircleShape,
                                    ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painterResource(R.drawable.ic_scroll_top),
                                        contentDescription = stringResource(R.string.sms_scroll_to_top),
                                        modifier = Modifier.size(22.dp).pressFeedback(interactions, showJump),
                                        tint = colors.onSurface,
                                    )
                                }
                            }
                        }
                        if (!spam && state.inboxDelete.isNotEmpty()) InboxDeleteDialog(state.inboxDelete.size, onAction)
                        val composePadding = remember(actionsBottom) {
                            BottomPadding(PaddingValues(end = 14.dp - Space.small)) { (actionsBottom() - Space.small).coerceAtLeast(0.dp) }
                        }
                        val composeShadowPadding = remember(actionsBottom) {
                            BottomPadding(PaddingValues(start = Space.small, top = Space.small, end = Space.small)) {
                                actionsBottom().coerceAtMost(Space.small)
                            }
                        }
                        AnimatedVisibility(
                            visible = showCompose,
                            modifier = Modifier.align(Alignment.BottomEnd)
                                .padding(composePadding),
                            enter = AppMotion.controlEnter,
                            exit = AppMotion.controlExit,
                        ) {
                            val interactions = remember { MutableInteractionSource() }
                            val dark = LocalAppDarkTheme.current
                            val colors = MaterialTheme.colorScheme
                            FloatingActionButton(
                                onClick = { if (showCompose) onAction(SmsAction.Write) },
                                modifier = Modifier.padding(composeShadowPadding).size(composeSize).then(
                                    if (showCompose) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() },
                                ).lightFloatingShadow(),
                                shape = CircleShape,
                                containerColor = if (dark) colors.surfaceContainerHigh else colors.surfaceContainerLowest,
                                contentColor = colors.onSurface,
                                elevation = if (dark) FloatingActionButtonDefaults.elevation()
                                else FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                                interactionSource = interactions,
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_new_message),
                                    contentDescription = stringResource(R.string.sms_new),
                                    modifier = Modifier.size(Space.large).pressFeedback(interactions, showCompose),
                                )
                            }
                        }
                    }
                    is SmsRoute.Thread -> key(visibleRoute.id) {
                        val visual = remember(state.threadPreferences.visual, globalStyle) {
                            state.threadPreferences.resolveStyle(globalStyle)
                        }
                        if (state.threadCustomizationOpen) key(visibleRoute.id) {
                            ThreadCustomizationScreen(
                                title = R.string.sms_thread_customization,
                                savedStyle = state.threadPreferences.visual,
                                globalStyle = globalStyle,
                                defaultScale = defaultTextScale,
                                saving = state.threadCustomizationSaving,
                                saveFailed = state.threadCustomizationFailed,
                                onSave = { onAction(SmsAction.SaveThreadCustomization(visibleRoute.id, it)) },
                                onClose = { onAction(SmsAction.CloseThreadCustomization(it)) },
                            )
                        } else threadStates.SaveableStateProvider(visibleRoute.id) {
                            ConversationTheme(visual.theme) {
                                val background = conversationBackground(visual.theme, LocalAppDarkTheme.current)
                                CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
                                    Box(Modifier.fillMaxSize().background(background), propagateMinConstraints = true) {
                                        SmsListTextMeasurement {
                                            MessageList(
                                                stateHolder, visibleRoute, threadRequest, messages, threadScroll,
                                                contacts, textCache, dateContext, visual, defaultTextScale, onAction,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    is SmsRoute.Composer -> Composer(state, onAction)
                }
            }
        }
    }
    val park: @Composable () -> Unit = {
        if (!inboxVisible && state.access.read && hasShownList) {
            Layout(
                content = retainedList,
                modifier = Modifier.clearAndSetSemantics { hideFromAccessibility() },
            ) { _, _ -> layout(0, 0) {} }
        }
    }
    return remember(content, park) { SmsInboxPresentation(content, park) }
}

internal val LocalInboxPresentationActive = staticCompositionLocalOf<State<Boolean>?> { null }

@Composable
internal fun inboxOverlayActive(onHide: () -> Unit): Boolean {
    val active = LocalInboxPresentationActive.current?.value != false
    if (!active) LaunchedEffect(Unit) { onHide() }
    return active
}

@Composable
internal fun <T : Any> StateFlow<SmsPagingPresentation<T>?>?.collectSmsPages(
    request: Any?,
    accessGeneration: Long,
    retainInactive: Boolean = false,
): LazyPagingItems<T> {
    val presentation = this?.collectAsStateWithLifecycle()?.value
    val pending = remember {
        val idle = LoadState.NotLoading(endOfPaginationReached = false)
        kotlinx.coroutines.flow.flowOf(androidx.paging.PagingData.empty<T>(androidx.paging.LoadStates(LoadState.Loading, idle, idle)))
    }
    val pages = presentation?.takeIf {
        it.accessGeneration == accessGeneration && (it.request == request || request == null && retainInactive)
    }?.pages
    return (pages ?: pending).collectAsLazyPagingItems()
}

@OptIn(ExperimentalCoroutinesApi::class)
@Composable
internal fun StateFlow<SmsPagingPresentation<SmsConversation>?>?.collectHomeSmsPages(
    request: InboxOptions?,
    accessGeneration: Long,
    active: Boolean,
): LazyPagingItems<SmsConversation> {
    val presentation = this?.collectAsStateWithLifecycle()?.value
    val binding = rememberUpdatedState(presentation?.takeIf {
        active && it.request == request && it.accessGeneration == accessGeneration
    }?.pages)
    val scope = remember(request) { request?.copy(pinned = emptySet()) }
    val pages = remember(scope, accessGeneration) {
        flow<PagingData<SmsConversation>> {
            if (binding.value == null) {
                val idle = LoadState.NotLoading(endOfPaginationReached = false)
                emit(PagingData.empty(LoadStates(LoadState.Loading, idle, idle)))
            }
            emitAll(snapshotFlow { binding.value }.filterNotNull().distinctUntilChanged().flatMapLatest { it })
        }
    }
    return pages.collectAsLazyPagingItems()
}

private val SmsRoute.motionDepth: Int
    get() = when (this) {
        SmsRoute.Inbox -> 0
        is SmsRoute.Thread -> 1
        is SmsRoute.Composer -> if (parent == null) 1 else 2
    }

private data class ConversationScrollPosition(
    val id: Long,
    val offset: Int,
    val page: java.lang.ref.WeakReference<androidx.paging.ItemSnapshotList<SmsConversation>>,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationList(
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
    spamScan: Flow<SmsScan?>,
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
                !state.threadActionRunning, !state.inboxActionRunning, state.inboxFolder.takeUnless { spam }, state.inboxFilters,
            )
        }
    }
    val active = LocalInboxPresentationActive.current?.value != false
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var spamToolsPage by rememberSaveable { mutableStateOf<SpamToolsPage?>(null) }
    val searching = searchOpen || query.isNotEmpty()
    if (active && BuildConfig.DEBUG && perfRecordingEnabled()) {
        val name = if (spam) "archive" else "inbox"
        PerfList(
            if (query.isBlank()) name else name + "_search", listState, conversations,
            rows.read && !waitingForSearch && !conversations.isLoadingFirstPage(), SmsConversation::listId,
        )
    }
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
    val controls by remember(current) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) {
            val state = current.value
            val preferences = state.inboxPreferences
            InboxControlsState(
                state.inboxFilters, state.inboxFolder, state.sims, preferences?.folderNames.orEmpty(), preferences != null,
                state.spamByMessage, state.inboxSelection, preferences?.pinned.orEmpty(), preferences?.muted.orEmpty(),
                state.inboxActionRunning, state.access.held, state.markAllReadRunning,
            )
        }
    }
    val toolbarPinned by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            layout.visibleItemsInfo.any { it.key == "inbox-controls" && it.offset <= layout.viewportStartOffset }
        }
    }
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
        modifier = Modifier.fillMaxSize().then(layoutFeedback),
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
                    InlineLoadingProgress(loading = active, modifier = Modifier.padding(vertical = Space.tiny))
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
                        onAction = if (rows.filters.copy(sim = null).hasRestrictions) {
                            { onAction(SmsAction.ApplyInboxFilters(InboxFilters())) }
                        } else null,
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
                        val previousDate = previous?.takeIf { it.individual }?.latest?.date
                        val day = remember(dayLabels, timestamp) { dayLabels.day(timestamp) }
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
                    item("inbox-older-loading", "loading") { InlineLoadingProgress(loading = true) }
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
    spamScan: Flow<SmsScan?>,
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
)

private class BottomPadding(
    other: PaddingValues = PaddingValues(),
    private val bottom: () -> Dp,
) : PaddingValues by other {
    override fun calculateBottomPadding(): Dp = bottom()
}

private val dailyInboxArrowSize = 14.dp

@Composable
private fun DailyInboxCards(counts: DailyInboxCounts?, enabled: Boolean, onSelect: (DailyInboxSection) -> Unit) {
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 18.sp)
    val textMeasurer = rememberTextMeasurer(cacheSize = 2)
    val inboxLabel = stringResource(DailyInboxSection.Inbox.title)
    val spamLabel = stringResource(DailyInboxSection.Spam.title)
    val density = LocalDensity.current
    val labelWidth = remember(textMeasurer, inboxLabel, spamLabel, labelStyle, density) {
        val width = maxOf(
            textMeasurer.measure(inboxLabel, labelStyle, maxLines = 1).size.width,
            textMeasurer.measure(spamLabel, labelStyle, maxLines = 1).size.width,
        )
        with(density) { width.toDp() }
    }
    val arrowWidth = if (enabled) dailyInboxArrowSize + Space.tiny else 0.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth - Space.small) / 2
        val availableLabelWidth = cardWidth - arrowWidth - Space.large - Space.small * 3
        val labelScale = (availableLabelWidth / labelWidth).coerceIn(0.83f, 1f)
        val fittedStyle = labelStyle.copy(fontSize = labelStyle.fontSize * labelScale)
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            DailyInboxSection.entries.forEach { section ->
                DailyInboxCard(
                    stringResource(section.title), fittedStyle, section.icon, section.count(counts), enabled,
                    Modifier.weight(1f).fillMaxHeight(),
                ) { onSelect(section) }
            }
        }
    }
}

@Composable
private fun DailyInboxCard(
    label: String,
    labelStyle: TextStyle,
    @DrawableRes icon: Int,
    count: Int?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = colors.onTertiaryContainer
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = colors.tertiaryContainer,
        contentColor = contentColor,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(Space.small)
                .semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.tiny)) {
                    Text(
                        label, Modifier.weight(1f, fill = false),
                        style = labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (enabled) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_forward),
                            contentDescription = null,
                            modifier = Modifier.size(dailyInboxArrowSize),
                        )
                    }
                }
                val countModifier = if (count == null) {
                    val unavailable = stringResource(R.string.sms_today_count_unavailable)
                    Modifier.clearAndSetSemantics { contentDescription = unavailable }
                } else Modifier
                Text(
                    if (count == null) "—" else localizedNumber(count),
                    modifier = countModifier,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
                )
            }
            Box(
                Modifier.size(Space.large).background(contentColor.copy(alpha = 0.09f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
internal fun MarkAllReadMenu(hasRole: Boolean, running: Boolean, onAction: (SmsAction) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SmsIconButton(
            R.drawable.ic_more,
            if (running) R.string.sms_mark_all_read_running else R.string.sms_more_options,
            { expanded = true },
        )
        if (!expanded || inboxOverlayActive { expanded = false }) AppDropdownMenu(expanded, { expanded = false }) {
            DropdownMenuItem(
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                        Text(stringResource(if (running) R.string.sms_mark_all_read_running else R.string.sms_mark_all_read))
                        Text(stringResource(R.string.sms_mark_all_read_scope), style = MaterialTheme.typography.bodySmall)
                    }
                },
                leadingIcon = { Icon(painterResource(R.drawable.ic_check), contentDescription = null) },
                enabled = hasRole && !running,
                onClick = {
                    expanded = false
                    onAction(SmsAction.MarkAllRead)
                },
            )
        }
    }
}

@Composable
private fun InboxToolbar(
    state: InboxControlsState,
    listState: LazyListState,
    updatingResults: Boolean,
    spam: Boolean,
    floating: Boolean,
    onMenu: () -> Unit,
    searching: Boolean,
    query: String,
    focusSearch: Boolean,
    searchFocused: MutableState<Boolean>,
    onSearch: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    var creatingFolder by rememberSaveable { mutableStateOf(false) }
    var renamingFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var deletingFolder by rememberSaveable { mutableStateOf<String?>(null) }
    val pinnedProgress = if (spam) null else animateFloatAsState(
        targetValue = if (floating) 1f else 0f,
        animationSpec = tween(AppMotion.feedbackMillis, easing = AppMotion.standard),
        label = "pinned toolbar opacity",
    )
    val actions: @Composable () -> Unit = {
        InboxFilterMenu(
            state.inboxFilters, state.foldersEnabled, onAction,
            markAllRead = when {
                state.markAllReadRunning -> MarkAllReadState.Running
                state.hasRole -> MarkAllReadState.Available
                else -> MarkAllReadState.Unavailable
            },
        )
        SmsIconButton(
            if (searching) R.drawable.ic_close else R.drawable.ic_search,
            if (searching) R.string.sms_close_search else R.string.sms_search,
            onSearch,
        )
        SmsIconButton(
            R.drawable.ic_settings,
            R.string.tab_settings,
            {
                focusManager.clearFocus()
                onMenu()
            },
        )
    }
    val toolbarBackground = remember(spam, colors.background, pinnedProgress) {
        if (spam) {
            Modifier
        } else {
            Modifier.drawWithCache {
                val gradient = Brush.verticalGradient(
                    0f to colors.background,
                    0.22f to colors.background.copy(alpha = 0.76f),
                    0.5f to colors.background.copy(alpha = 0.35f),
                    0.8f to colors.background.copy(alpha = 0.08f),
                    1f to colors.background.copy(alpha = 0f),
                )
                onDrawBehind {
                    val alpha = pinnedProgress?.value ?: 0f
                    if (alpha > 0f) drawRect(gradient, alpha = alpha)
                }
            }
        }
    }
    val sizeMotion = remember { Modifier.animateContentSize(tween(AppMotion.layoutMillis, easing = AppMotion.standard)) }
    Column(
        Modifier.perfUi("sticky_controls").fillMaxWidth().then(toolbarBackground)
            .then(if (spam) Modifier.background(colors.background) else sizeMotion)
            .padding(top = if (spam) 0.dp else Space.medium, bottom = Space.small),
        verticalArrangement = Arrangement.spacedBy(if (spam) 0.dp else Space.small),
    ) {
        if (spam) {
            SpamListControls(state, listState, searching, onSearch, {
                focusManager.clearFocus()
                onMenu()
            }, onAction)
        } else {
            val dark = LocalAppDarkTheme.current
            val tint = if (dark) colors.surfaceContainerHigh else colors.surfaceContainerLow
            val floatingSurface = Modifier.lightFloatingShadow { pinnedProgress?.value ?: 0f }
                .glassSurface(CircleShape, tint) { pinnedProgress?.value ?: 0f }
            val openFolderDialog = {
                focusManager.clearFocus()
                creatingFolder = true
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = if (dark) 0.dp else Space.tiny),
                horizontalArrangement = Arrangement.spacedBy(Space.tiny),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InboxTabs(
                    state, openFolderDialog, onAction, Modifier.weight(1f).then(floatingSurface),
                    onRenameFolder = {
                        focusManager.clearFocus()
                        renamingFolder = it
                    },
                    onDeleteFolder = {
                        focusManager.clearFocus()
                        deletingFolder = it
                    },
                )
                Surface(modifier = floatingSurface, shape = CircleShape, color = Color.Transparent) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) { actions() }
                }
            }
        }
        if (spam || searching) {
            Box(if (spam) sizeMotion else Modifier) {
                if (searching) {
                    Box(Modifier.fillMaxWidth().padding(top = if (spam) Space.small else 0.dp).clip(CircleShape)) {
                        val active = LocalInboxPresentationActive.current
                        val enabled = active?.value != false
                        DisposableEffect(searchFocused) {
                            onDispose { searchFocused.value = false }
                        }
                        MessageSearchField(
                            query,
                            { action -> if (active?.value != false) onAction(action) },
                            modifier = Modifier.onFocusChanged { searchFocused.value = it.isFocused }
                                .focusProperties { canFocus = active?.value != false },
                            autoFocus = enabled && focusSearch,
                            enabled = enabled,
                        )
                        InlineLoadingProgress(updatingResults, Modifier.align(Alignment.BottomCenter))
                    }
                }
            }
        }
    }
    val folderToRename = renamingFolder
    if (!spam && (creatingFolder || folderToRename != null) && inboxOverlayActive {
        creatingFolder = false
        renamingFolder = null
    }) {
        InboxFolderNameSheet(
            original = folderToRename,
            folders = state.folderNames,
            close = {
                creatingFolder = false
                renamingFolder = null
            },
            save = {
                onAction(
                    if (folderToRename == null) SmsAction.CreateInboxFolder(it)
                    else SmsAction.RenameInboxFolder(folderToRename, it),
                )
            },
        )
    }
    val folderToDelete = deletingFolder
    if (!spam && folderToDelete != null && inboxOverlayActive { deletingFolder = null }) {
        AppAlertDialog(
            onDismissRequest = { deletingFolder = null },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.sms_inbox_delete_folder)) },
            text = { Text(stringResource(R.string.sms_inbox_delete_folder_confirm, folderToDelete)) },
            confirmButton = {
                TextButton(onClick = {
                    deletingFolder = null
                    onAction(SmsAction.DeleteInboxFolder(folderToDelete))
                }) {
                    Text(stringResource(R.string.sms_inbox_delete_confirm_button), color = colors.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingFolder = null }) { Text(stringResource(R.string.sms_cancel_send)) }
            },
        )
    }
}

@Composable
private fun InboxTabs(
    state: InboxControlsState,
    onAddFolder: () -> Unit,
    onAction: (SmsAction) -> Unit,
    modifier: Modifier,
    onRenameFolder: (String) -> Unit,
    onDeleteFolder: (String) -> Unit,
) {
    val sims = remember(state.sims) { state.sims.filter { it.slot >= 0 }.distinctBy { it.id }.sortedBy { it.slot } }
    val folders = state.folderNames
    val enabled = state.foldersEnabled
    val selectedSim = state.inboxFilters.sim
    val selectedFolder = state.inboxFolder
    val tabs = rememberLazyListState()
    val folderIndex = folders.indexOfFirst { it == selectedFolder }
    val simIndex = sims.indexOfFirst { it.id == selectedSim }
    val selectedIndex = when {
        folderIndex >= 0 -> 1 + sims.size + folderIndex
        simIndex >= 0 -> 1 + simIndex
        else -> 0
    }
    LaunchedEffect(selectedFolder, selectedSim, selectedIndex) {
        val layout = tabs.layoutInfo
        val selected = layout.visibleItemsInfo.firstOrNull { it.index == selectedIndex }
        if (selected == null || selected.offset < layout.viewportStartOffset ||
            selected.offset + selected.size > layout.viewportEndOffset
        ) {
            tabs.animateScrollToItem(selectedIndex)
        }
    }
    Surface(modifier = modifier, shape = CircleShape, color = Color.Transparent) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(
                modifier = Modifier.weight(1f).selectableGroup(),
                state = tabs,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                item("all", "sim") {
                    InboxTab(
                        stringResource(R.string.sms_sim_tab_all),
                        stringResource(R.string.sms_filter_all_sims),
                        selected = selectedSim == null && selectedFolder == null,
                        enabled = enabled,
                    ) { onAction(SmsAction.SelectInboxSim(null)) }
                }
                items(sims, key = { "sim-${it.id}" }, contentType = { "sim" }) { sim ->
                    InboxTab(
                        stringResource(R.string.sms_sim_tab_slot, localizedNumber(sim.slot + 1)),
                        simLabel(sim),
                        selected = selectedFolder == null && selectedSim == sim.id,
                        enabled = enabled,
                    ) { onAction(SmsAction.SelectInboxSim(sim.id)) }
                }
                items(folders, key = { "folder-$it" }, contentType = { "folder" }) { folder ->
                    InboxFolderTab(
                        folder,
                        selected = selectedFolder == folder,
                        enabled = enabled,
                        onSelect = { onAction(SmsAction.SelectInboxFolder(folder)) },
                        onAdd = { onAction(SmsAction.OpenFolderPicker(folder)) },
                        onRename = { onRenameFolder(folder) },
                        onDelete = { onDeleteFolder(folder) },
                    )
                }
            }
            SmsIconButton(R.drawable.ic_add, R.string.sms_inbox_new_folder, onAddFolder, enabled = enabled)
        }
    }
}

@Composable
private fun InboxFolderTab(
    folder: String,
    selected: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
    onAdd: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        InboxTab(
            folder, folder, selected, enabled, Modifier.widthIn(max = 144.dp),
            onLongClick = { menuOpen = true }, onClick = onSelect,
        )
        val folderMenuActive = !menuOpen || inboxOverlayActive { menuOpen = false }
        if (folderMenuActive) AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            Text(
                folder,
                modifier = Modifier.padding(horizontal = Space.medium, vertical = Space.small).semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sms_folder_add_conversations)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onAdd()
                },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sms_inbox_rename_folder)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_edit), contentDescription = null) },
                onClick = {
                    menuOpen = false
                    onRename()
                },
            )
            HorizontalDivider(Modifier.padding(horizontal = Space.medium, vertical = Space.tiny), color = colors.outlineVariant)
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sms_inbox_delete_folder), color = colors.error) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null, tint = colors.error) },
                onClick = {
                    menuOpen = false
                    onDelete()
                },
            )
        }
    }
}

@Composable
private fun InboxTab(
    label: String,
    description: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val background = if (selected) colors.tertiaryContainer else Color.Transparent
    val shape = RoundedCornerShape(16.dp)
    val interactions = remember { MutableInteractionSource() }
    val interaction = if (onLongClick == null) {
        Modifier.selectable(
            selected, interactionSource = interactions, indication = null,
            enabled = enabled, role = Role.Tab, onClick = onClick,
        )
    } else {
        Modifier.combinedClickable(
            interactionSource = interactions,
            indication = null,
            enabled = enabled,
            role = Role.Tab,
            onLongClickLabel = stringResource(R.string.sms_inbox_folder_actions),
            onLongClick = onLongClick,
            onClick = onClick,
        ).semantics { this.selected = selected }
    }
    Box(
        modifier = modifier.widthIn(min = 54.dp).heightIn(min = Space.touch)
            .then(interaction)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.matchParentSize().padding(horizontal = 1.dp, vertical = Space.small)
                .clip(shape).background(background).indication(interactions, ripple()),
        )
        Text(
            label,
            modifier = Modifier.padding(horizontal = Space.small, vertical = Space.compact).clearAndSetSemantics {},
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = if (selected) colors.onTertiaryContainer else colors.secondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val defaultArchiveMessageStyle = ConversationStyle()
private val archiveMessageBubbleShape = messageBubbleShape(leading = true)

@Composable
private fun SpamMessageListRow(
    message: SmsMessageRow,
    contact: SmsContact?,
    timeLabel: (Long) -> String,
    bubble: BubbleColors,
    textScale: Float,
    textCache: SmsTextCache,
    restoreEnabled: Boolean,
    onAction: (SmsAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember(message.id) { mutableStateOf<Boolean?>(null) }
    Row(
        Modifier.perfUi("archive_message").fillMaxWidth().padding(bottom = Space.medium).clip(MaterialTheme.shapes.large)
            .combinedClickable(
                onClickLabel = stringResource(R.string.sms_spam_open_conversation),
                onLongClickLabel = stringResource(R.string.sms_message_actions),
                onLongClick = { menuOpen = true },
                onClick = { onAction(SmsAction.OpenThread(message, fromSearch = true, spam = true)) },
            )
            .padding(start = Space.small, top = Space.tiny),
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SmsAvatar(contact, size = 32.dp)
        Column(
            Modifier.weight(1f).padding(top = Space.tiny),
            verticalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmsIdentity(contact, message.address, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall)
                if (!message.read) {
                    val unread = pluralStringResource(R.plurals.sms_unread, 1, localizedNumber(1))
                    Box(
                        Modifier.size(7.dp).background(colors.tertiary, CircleShape)
                            .semantics { contentDescription = unread },
                    )
                }
            }
            Surface(
                modifier = Modifier.widthIn(max = 440.dp),
                shape = archiveMessageBubbleShape,
                color = bubble.background,
                contentColor = bubble.content,
            ) {
                SmsBubbleText(
                    message, textCache, textScale, Color.Unspecified,
                    Modifier.padding(horizontal = Space.compact, vertical = Space.small),
                )
            }
            Text(
                remember(message.date, timeLabel) { timeLabel(message.date) },
                modifier = Modifier.padding(horizontal = Space.tiny),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
        Box {
            AppIconButton(
                R.drawable.ic_more, R.string.sms_message_actions, { menuOpen = true }, animateIconChanges = false,
            )
            if (menuOpen != null && inboxOverlayActive { menuOpen = null }) AppDropdownMenu(expanded = menuOpen == true, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.diagnostics_report_classification)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_flag), contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onAction(SmsAction.ReportClassification(message, archived = true))
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sms_not_spam)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_inbox), contentDescription = null) },
                    enabled = restoreEnabled,
                    onClick = {
                        menuOpen = false
                        onAction(SmsAction.ChangeMessageSpam(message.threadId, message.id))
                    },
                )
            }
        }
    }
}

private data class ConversationRowStyles(val title: TextStyle, val phone: TextStyle, val date: TextStyle, val preview: TextStyle)

@Composable
private fun conversationRowStyles(spam: Boolean): ConversationRowStyles {
    val type = MaterialTheme.typography
    return remember(type, spam) {
        val title = type.titleMedium.copy(
            fontSize = if (spam) 16.sp else 18.sp,
            lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
        )
        ConversationRowStyles(
            title, title.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
            if (spam) type.labelMedium else type.bodyMedium.copy(lineHeight = 20.sp),
            type.bodyMedium.copy(
                fontSize = 14.sp, lineHeight = 22.sp,
                fontWeight = if (spam) FontWeight.Normal else FontWeight.Light,
            ),
        )
    }
}

private val conversationSelectionSpec = tween<Color>(AppMotion.feedbackMillis, easing = AppMotion.standard)
private val conversationSectionShape = RoundedCornerShape(Space.gutter)
private val conversationSectionStartShape = RoundedCornerShape(topStart = Space.gutter, topEnd = Space.gutter)
private val conversationSectionEndShape = RoundedCornerShape(bottomStart = Space.gutter, bottomEnd = Space.gutter)

@Composable
private fun ConversationRow(
    conversation: SmsConversation,
    contact: SmsContact?,
    textCache: SmsTextCache,
    date: String,
    startsSection: Boolean,
    endsSection: Boolean,
    sectionGap: Boolean,
    selecting: Boolean,
    checked: Boolean,
    muted: Boolean,
    blocked: Boolean?,
    folder: String?,
    actionsEnabled: Boolean,
    hasRole: Boolean,
    badgeLabel: (Int) -> String,
    styles: ConversationRowStyles,
    spam: Boolean,
    onAction: (SmsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val row = conversation.latest
    var menuOpen by remember { mutableStateOf<Boolean?>(null) }
    val toggle = { onAction(SmsAction.SelectInboxThread(conversation.inboxTarget())) }
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val previewUsesVazirmatn = styles.preview.fontFamily == vazirmatn
    val shape = when {
        spam -> MaterialTheme.shapes.large
        startsSection && endsSection -> conversationSectionShape
        startsSection -> conversationSectionStartShape
        endsSection -> conversationSectionEndShape
        else -> RectangleShape
    }
    val baseColor = colors.surfaceContainerLow
    val selectedColor = colors.secondaryContainer
    val animation = remember(baseColor, selectedColor) { mutableStateOf<Animatable<Color, AnimationVector4D>?>(null) }
    if (checked || animation.value != null) {
        LaunchedEffect(checked, animation) {
            val animatable = animation.value ?: Animatable(baseColor, Color.VectorConverter(baseColor.colorSpace))
                .also { animation.value = it }
            animatable.animateTo(if (checked) selectedColor else baseColor, conversationSelectionSpec)
        }
    }
    val inheritedContentColor = LocalContentColor.current
    val activeAnimation = animation.value
    val contentColor = if (activeAnimation == null) colors.contentColorFor(baseColor).takeUnless { it == Color.Unspecified } ?: inheritedContentColor else {
        val animatedContentColor by remember(activeAnimation, colors, inheritedContentColor) {
            derivedStateOf {
                colors.contentColorFor(activeAnimation.value)
                    .takeUnless { it == Color.Unspecified } ?: inheritedContentColor
            }
        }
        animatedContentColor
    }
    val divider = !spam && !endsSection
    val dividerColor = colors.outlineVariant
    val dividerThickness = DividerDefaults.Thickness
    Layout(
        modifier = modifier.perfUi("conversation_row").fillMaxWidth()
            .padding(top = if (sectionGap && !spam) Space.medium else 0.dp, bottom = if (spam) Space.small else 0.dp)
            .clip(shape)
            .drawWithCache {
                val lineWidth = dividerThickness.toPx()
                val startInset = 68.dp.roundToPx().toFloat()
                val endInset = Space.compact.roundToPx().toFloat()
                val left = if (rtl) endInset else startInset
                val right = size.width - if (rtl) startInset else endInset
                val y = size.height - dividerThickness.roundToPx() + lineWidth / 2
                onDrawBehind {
                    drawRect(animation.value?.value ?: baseColor)
                    if (divider && right > left) {
                        drawLine(dividerColor, Offset(left, y), Offset(right, y), strokeWidth = lineWidth)
                    }
                }
            }
            .then(if (selecting) Modifier.semantics { selected = checked } else Modifier)
            .combinedClickable(
                onLongClickLabel = stringResource(if (selecting) R.string.sms_inbox_select else R.string.sms_inbox_row_actions),
                onLongClick = {
                    if (selecting) toggle() else {
                        if (!spam) onAction(SmsAction.LoadInboxBlockStatus(conversation.inboxTarget()))
                        menuOpen = true
                    }
                },
                onClick = {
                    if (selecting) toggle()
                    else onAction(SmsAction.OpenThread(row, fromSearch = conversation.searchQuery.isNotBlank(), spam = spam))
                },
            ),
        content = {
            val noPreviewIndicators = !conversation.pinned && conversation.unread == 0
            val preview: @Composable (Modifier) -> Unit = { width ->
                ConversationPreview(
                    row, conversation.previewText, textCache, previewUsesVazirmatn,
                    styles.preview, colors.onSurfaceVariant, rtl, width,
                )
            }
            val heading: @Composable () -> Unit = {
                ConversationRowHeading(contact, row.address, date, muted, styles, contentColor, colors.onSurfaceVariant, rtl)
            }
            val avatar: @Composable () -> Unit = {
                if (checked) {
                    Box(
                        Modifier.size(44.dp).background(colors.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = colors.onPrimary)
                    }
                } else SmsAvatar(contact, size = if (spam) Space.extraLarge else 44.dp)
            }
            val previewGroup: @Composable () -> Unit = {
                if (noPreviewIndicators) {
                    preview(Modifier.fillMaxWidth())
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        preview(Modifier.weight(1f))
                        when {
                            conversation.pinned && conversation.unread > 0 -> Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(Space.tiny),
                            ) {
                                ConversationPin()
                                ConversationUnreadBadge(conversation.unread, badgeLabel)
                            }
                            conversation.pinned -> ConversationPin(Modifier.align(Alignment.Bottom))
                            else -> ConversationUnreadBadge(conversation.unread, badgeLabel)
                        }
                    }
                }
            }
            if (!spam) {
                Layout(
                    modifier = Modifier.padding(Space.compact),
                    content = {
                        avatar()
                        heading()
                        previewGroup()
                    },
                    measurePolicy = conversationRowMeasurePolicy,
                )
            } else {
                Row(
                    Modifier.padding(
                        start = Space.compact, end = if (!selecting) Space.tiny else Space.compact,
                        top = Space.compact, bottom = Space.compact,
                    ),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    avatar()
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        heading()
                        previewGroup()
                    }
                    if (!selecting) {
                        Box {
                            CompositionLocalProvider(LocalContentColor provides contentColor) {
                                AppIconButton(
                                    R.drawable.ic_more,
                                    R.string.sms_message_actions,
                                    onClick = { menuOpen = true },
                                    animateIconChanges = false,
                                )
                            }
                            if (menuOpen != null && inboxOverlayActive { menuOpen = null }) {
                                InboxConversationMenu(
                                    conversation, true, menuOpen == true, { menuOpen = false }, onAction,
                                    actionsEnabled = actionsEnabled, hasRole = hasRole,
                                )
                            }
                        }
                    }
                }
            }
            if (!spam && menuOpen != null && inboxOverlayActive { menuOpen = null }) {
                InboxConversationMenu(
                    conversation, false, menuOpen == true && !selecting, { menuOpen = false }, onAction,
                    actionsEnabled = actionsEnabled, hasRole = hasRole, muted = muted, blocked = blocked, folder = folder,
                )
            }
        },
    ) { children, constraints ->
        val row = children[0].measure(constraints.copy(minHeight = 0))
        val anchor = children.getOrNull(1)?.measure(Constraints())
        val height = row.height + if (divider) dividerThickness.roundToPx() else 0
        layout(row.width, constraints.constrainHeight(height)) {
            row.placeRelative(0, 0)
            anchor?.placeRelative(0, 0)
        }
    }
}

private val conversationRowMeasurePolicy = MeasurePolicy { children, constraints ->
    val available = constraints.copy(minWidth = 0, minHeight = 0)
    val avatar = children[0].measure(available)
    val avatarGap = minOf(Space.compact.roundToPx(), available.maxWidth - avatar.width)
    val textX = avatar.width + avatarGap
    val textWidth = if (available.hasBoundedWidth) available.maxWidth - textX else Constraints.Infinity
    val heading = children[1].measure(available.copy(maxWidth = textWidth))
    val headingGap = minOf(2.dp.roundToPx(), available.maxHeight - heading.height)
    val preview = children[2].measure(
        available.copy(
            maxWidth = textWidth,
            maxHeight = if (available.hasBoundedHeight) available.maxHeight - heading.height - headingGap else Constraints.Infinity,
        ),
    )
    val contentHeight = heading.height + headingGap + preview.height
    val height = maxOf(avatar.height, contentHeight)
    val width = constraints.constrainWidth(textX + maxOf(heading.width, preview.width))
    layout(width, height) {
        avatar.placeRelative(0, Alignment.CenterVertically.align(avatar.height, height))
        val contentY = Alignment.CenterVertically.align(contentHeight, height)
        heading.placeRelative(textX, contentY)
        preview.placeRelative(textX, contentY + heading.height + headingGap)
    }
}

@Composable
private fun ConversationRowHeading(
    contact: SmsContact?,
    address: String,
    date: String,
    muted: Boolean,
    styles: ConversationRowStyles,
    titleColor: Color,
    secondaryColor: Color,
    rtl: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        if (muted) {
            Icon(
                painterResource(R.drawable.ic_mute), stringResource(R.string.sms_inbox_muted),
                Modifier.align(Alignment.CenterVertically).size(16.dp), tint = secondaryColor,
            )
        }
        SmsIdentity(
            contact, address, Modifier.weight(1f).alignByBaseline(),
            style = styles.title, color = titleColor, phoneStyle = styles.phone,
        )
        Text(
            date,
            modifier = Modifier.widthIn(max = 104.dp).alignByBaseline(),
            style = styles.date,
            color = secondaryColor,
            textAlign = if (rtl) TextAlign.Left else TextAlign.Right,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ConversationPreview(
    row: SmsMessageRow,
    preparedPreview: String?,
    textCache: SmsTextCache,
    baseUsesVazirmatn: Boolean,
    style: TextStyle,
    color: Color,
    rtl: Boolean,
    modifier: Modifier,
) {
    val textModifier = modifier.perfUi("conversation_preview", row.body.length)
    val alignment = if (rtl) TextAlign.Right else TextAlign.Left
    val preview = preparedPreview ?: remember(textCache, row.body) { textCache.preview(row.body) }
    val annotated = if (baseUsesVazirmatn) null else smsPreviewText(preview, textCache)
    if (annotated == null) {
        Text(preview, textModifier, color = color, style = style, textAlign = alignment, maxLines = 2, overflow = TextOverflow.Ellipsis)
    } else {
        Text(annotated, textModifier, color = color, style = style, textAlign = alignment, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ConversationPin(modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_pin),
        stringResource(R.string.sms_inbox_pinned),
        modifier.size(16.dp),
        tint = if (LocalAppDarkTheme.current) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF8C8C91),
    )
}

@Composable
private fun ConversationUnreadBadge(count: Int, format: (Int) -> String) {
    val number = remember(count, format) { format(count) }
    val label = pluralStringResource(R.plurals.sms_unread, count, number)
    Text(
        number,
        modifier = Modifier.clearAndSetSemantics { contentDescription = label }
            .background(unreadBadgeColor(), CircleShape)
            .layout { measurable, constraints ->
                val limit = minOf(constraints.maxWidth, constraints.maxHeight)
                val content = measurable.measure(Constraints(maxWidth = limit, maxHeight = limit))
                val diameter = maxOf(24.dp.roundToPx(), content.width, content.height).coerceAtMost(limit)
                layout(diameter, diameter) {
                    content.placeRelative((diameter - content.width) / 2, (diameter - content.height) / 2)
                }
            }
            .padding(horizontal = 5.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun SmsAccessPanel(access: SmsAccess, onAction: (SmsAction) -> Unit) {
    val description = when {
        !access.roleReady -> R.string.sms_role_pending
        !access.available -> R.string.sms_role_unavailable
        !access.held -> R.string.sms_role_description
        else -> R.string.sms_role_active
    }
    AppPanel {
        Column(Modifier.fillMaxWidth().padding(Space.medium)) {
            Text(stringResource(description), style = MaterialTheme.typography.bodyMedium)
            when {
                access.roleReady && access.available && !access.held -> {
                    TextButton(onClick = { onAction(SmsAction.RequestRole) }) {
                        Text(stringResource(R.string.sms_role_request))
                    }
                }
                access.roleReady && access.held && access.missingSmsPermissions().isNotEmpty() -> {
                    Text(
                        stringResource(R.string.sms_permissions_description),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Messages)) }) {
                        Text(stringResource(R.string.sms_permissions_request))
                    }
                }
            }
        }
    }
}

@Composable
internal fun MessageSearchField(
    query: String,
    onAction: (SmsAction) -> Unit,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    autoFocus: Boolean = false,
    enabled: Boolean = true,
) {
    UnicodeTextField(
        value = query,
        onValueChange = { onAction(SmsAction.Search(it)) },
        label = stringResource(R.string.sms_search),
        modifier = modifier.fillMaxWidth(),
        kind = InputKind.Search,
        autoFocus = autoFocus,
        enabled = enabled,
        trailingIcon = if (onClose == null) null else {
            { SmsIconButton(R.drawable.ic_close, R.string.sms_close_search, onClose) }
        },
    )
}

@Composable
internal fun SmsPermissionSettings(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val access = state.access
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SmsAccessPanel(state.access, onAction)
        AppPanel {
            PermissionSetting(
                R.string.tab_contacts, R.string.sms_contacts_access_description,
                R.string.sms_contacts_permission, access.contacts,
            ) { onAction(SmsAction.RequestPermission(SmsPermission.Contacts)) }
            if (access.available) {
                AppPanelDivider()
                PermissionSetting(
                    R.string.sms_sim_access_title, R.string.sms_sim_access_description,
                    R.string.sms_sim_access_request, access.sims,
                ) { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }
            }
        }
        TextButton(onClick = { onAction(SmsAction.OpenPermissionSettings) }) {
            Text(stringResource(R.string.sms_permission_settings))
        }
    }
}

@Composable
private fun PermissionSetting(
    @StringRes title: Int,
    @StringRes description: Int,
    @StringRes requestLabel: Int,
    granted: Boolean,
    onRequest: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.tiny),
    ) {
        Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(description),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (granted) {
            Text(
                stringResource(R.string.sms_permission_granted),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        } else {
            TextButton(onClick = onRequest) { Text(stringResource(requestLabel)) }
        }
    }
}

@Composable
internal fun contactFor(
    address: String,
    contacts: SmsContacts?,
    allowed: Boolean,
    revision: Long,
    size: Dp = 44.dp,
): SmsContact? {
    if (!allowed || contacts == null || address.isBlank()) return null
    val pixels = with(LocalDensity.current) { size.roundToPx().coerceAtLeast(1) }
    val lookupKey = remember(contacts, address) { contacts.lookupKey(address) } ?: return null
    return key(lookupKey, contacts, revision, pixels) {
        val cached = remember { contacts.cached(lookupKey, pixels, revision) }
        if (cached?.complete == true) {
            cached.contact
        } else {
            produceState(cached?.contact) {
                contacts.loadUncached(lookupKey, pixels, revision)?.let { value = it }
            }.value
        }
    }
}

@Composable
internal fun localizedNumber(number: Int): String {
    val locale = LocalAppLocale.current
    return remember(number, locale) { NumberFormat.getIntegerInstance(locale).format(number) }
}

@Composable
internal fun rememberSmsDateFormatter(
    skeleton: String,
    persianPattern: String? = null,
    zone: TimeZone? = null,
): LocalizedDateFormat {
    val locale = LocalAppDateLocale.current
    return remember(skeleton, locale, persianPattern, zone) {
        val pattern = when {
            locale.hasEnglishPersianDates() -> when (skeleton) {
                "MMMd" -> "d MMM"
                "yMMMd" -> "d MMM y"
                "yMMMMd" -> "d MMMM y"
                "MMMMEEEEd" -> "EEEE, d MMMM"
                "yMMMMEEEEd" -> "EEEE, d MMMM y"
                "yMMMdHm" -> "d MMM y, HH:mm"
                "yMMMdhm" -> "d MMM y, h:mm a"
                else -> null
            }
            locale.language == "fa" -> persianPattern
            else -> null
        }
        val formatter = if (pattern == null) LocalizedDateFormat.getInstanceForSkeleton(skeleton, locale)
        else SimpleDateFormat(pattern, locale)
        if (zone != null) formatter.timeZone = zone
        formatter
    }
}

private fun java.util.Locale.hasEnglishPersianDates(): Boolean =
    language == "en" && getUnicodeLocaleType("ca") == "persian"

@Composable
internal fun rememberMessageClock(zone: TimeZone? = null): LocalizedDateFormat {
    val context = LocalContext.current
    val clock = if (android.text.format.DateFormat.is24HourFormat(context)) "Hm" else "hm"
    return rememberSmsDateFormatter(clock, zone = zone)
}

@Composable
internal fun rememberMessageTimeLabel(zone: TimeZone? = null): (Long) -> String {
    val clock = rememberMessageClock(zone)
    return remember(clock) {
        val labels = LruCache<Long, String>(96)
        val format: (Long) -> String = { timestamp: Long ->
            labels[timestamp] ?: clock.format(Date(timestamp)).also { labels.put(timestamp, it) }
        }
        format
    }
}

@Composable
internal fun rememberMessageClipboard(): ClipboardManager? {
    val context = LocalContext.current
    return remember(context) { context.getSystemService(ClipboardManager::class.java) }
}

@Composable
internal fun smsTime(timestamp: Long): String {
    val locale = LocalAppDateLocale.current
    if (locale.hasEnglishPersianDates()) {
        val skeleton = if (android.text.format.DateFormat.is24HourFormat(LocalContext.current)) "yMMMdHm" else "yMMMdhm"
        val formatter = rememberSmsDateFormatter(skeleton)
        return remember(timestamp, formatter) { formatter.format(Date(timestamp)) }
    }
    return remember(timestamp, locale) {
        LocalizedDateFormat.getDateTimeInstance(LocalizedDateFormat.SHORT, LocalizedDateFormat.SHORT, locale)
            .format(Date(timestamp))
    }
}

internal fun <T> duplicateRowIndices(rows: List<T>, id: (T) -> Long): Set<Int> = buildSet {
    val seen = androidx.collection.MutableLongSet(rows.size)
    rows.forEachIndexed { index, row -> if (!seen.add(id(row))) add(index) }
}

internal fun LazyPagingItems<*>.isLoadingFirstPage(): Boolean =
    itemCount == 0 && loadState.refresh is LoadState.Loading

internal fun LazyListScope.pagingBoundary(items: LazyPagingItems<*>, newer: Boolean) {
    val direction = if (newer) "newer" else "older"
    if (newer && items.itemCount > 0 && items.loadState.refresh is LoadState.Error) {
        item("refresh-retry", "retry") { ErrorRow(items::retry) }
    }
    when (if (newer) items.loadState.prepend else items.loadState.append) {
        is LoadState.Loading -> Unit
        is LoadState.Error -> item("$direction-retry", "retry") {
            TextButton(onClick = items::retry) { Text(stringResource(R.string.sms_retry)) }
        }
        is LoadState.NotLoading -> Unit
    }
}

@Composable
internal fun ResetListOnChange(list: LazyListState, value: String, enabled: Boolean = true) {
    var previous by rememberSaveable { mutableStateOf(value) }
    LaunchedEffect(list, value, enabled) {
        if (enabled && previous != value) {
            list.scrollToItem(0)
            previous = value
        }
    }
}

@Composable
internal fun ErrorRow(onRetry: () -> Unit) {
    AppPanel {
        Column(Modifier.fillMaxWidth().padding(Space.medium)) {
            Text(stringResource(R.string.sms_read_error), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.sms_retry)) }
        }
    }
}
