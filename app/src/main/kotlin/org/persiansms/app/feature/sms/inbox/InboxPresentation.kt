package org.persiansms.app.feature.sms.inbox

import org.persiansms.app.feature.sms.isLoadingFirstPage

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.sms.HistoryScanProgress
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.Space
import org.persiansms.app.design.glassSurface
import org.persiansms.app.design.lightFloatingShadow
import org.persiansms.app.design.pressFeedback
import org.persiansms.app.feature.sms.Composer
import org.persiansms.app.feature.sms.ConversationTheme
import org.persiansms.app.feature.sms.FolderConversationPicker
import org.persiansms.app.feature.sms.InboxDeleteDialog
import org.persiansms.app.feature.sms.LocalInboxPresentationActive
import org.persiansms.app.feature.sms.MessageList
import org.persiansms.app.feature.sms.ResetListOnChange
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsListTextMeasurement
import org.persiansms.app.feature.sms.SmsRoute
import org.persiansms.app.feature.sms.SmsTextCache
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.ThreadCustomizationScreen
import org.persiansms.app.feature.sms.ThreadOptions
import org.persiansms.app.feature.sms.conversationBackground
import org.persiansms.app.feature.sms.homeSmsTab
import org.persiansms.app.feature.sms.pagingSearchQuery
import org.persiansms.app.feature.sms.rememberSmsDateContext
import org.persiansms.app.feature.sms.threadPagingRequest
import org.persiansms.app.feature.sms.title
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsMessageRow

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
    spamScan: Flow<HistoryScanProgress?> = emptyFlow(),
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
    val contactsTab = !spam && state.contactsTab
    val folder = state.inboxFolder.takeUnless { spam || contactsTab }
    val filters = state.inboxFilters(spam)
    val inboxScroll = key(state.readAccessGeneration) { rememberLazyListState() }
    val tab = state.homeSmsTab(spam)
    val startRequest = state.homeStartRequests[tab] ?: 0
    var returnPosition by remember(conversations, state.readAccessGeneration, pagingQuery, filters, startRequest, individual, folder, contactsTab) {
        mutableStateOf<ConversationScrollPosition?>(null)
    }
    val destinationState = key(state.readAccessGeneration) { rememberSaveableStateHolder() }
    val inboxScope = remember(filters, pagingQuery, startRequest, individual, folder, contactsTab) {
        "$filters:$pagingQuery:$startRequest:$individual:$folder:$contactsTab"
    }
    val dateContext = rememberSmsDateContext()
    val inboxVisible = active && route == SmsRoute.Inbox
    var previousTab by remember(state.readAccessGeneration) { mutableStateOf(tab to conversations) }
    SideEffect {
        val (oldTab, oldItems) = previousTab
        if (inboxVisible && oldTab != tab && pagingQuery.isBlank() &&
            oldItems.itemCount > 0 && !oldItems.loadState.prepend.endOfPaginationReached
        ) {
            onAction(SmsAction.JumpToConversationStart(oldTab))
        }
        previousTab = tab to conversations
    }
    val inboxActive = rememberUpdatedState(inboxVisible)
    val searchFocused = remember(spam, state.readAccessGeneration) { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val waitingForSearch = state.access.read && (
        !state.inboxPagingReady(spam) ||
            query.isNotBlank() && conversations.isLoadingFirstPage()
        )
    val showEmpty = state.access.read && !waitingForSearch && conversations.itemCount == 0 &&
        conversations.loadState.refresh is LoadState.NotLoading &&
        (folder == null || query.isNotBlank() || filters.hasRestrictions ||
            conversations.loadState.append.endOfPaginationReached)
    val hasInlineAction = showEmpty && query.isBlank() && !filters.hasRestrictions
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
                onAction(SmsAction.JumpToConversationStart(tab))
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
                onSettled = { onAction(SmsAction.ConversationPageSettled(it)) },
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
                                            onAction(SmsAction.JumpToConversationStart(tab))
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
                                    painterResource(R.drawable.ic_add),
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
