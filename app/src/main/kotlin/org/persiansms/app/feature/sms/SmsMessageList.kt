package org.persiansms.app.feature.sms

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.persiansms.app.R
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.ThreadAppearance
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.EmptyState
import org.persiansms.app.design.LocalAppDateLocale
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space
import org.persiansms.app.design.chatPalette
import org.persiansms.app.sms.SmsAccess
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsKey
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.key as smsKey
import org.persiansms.app.sms.smsDestination

private data class ThreadContent(
    val access: SmsAccess,
    val threadQuery: String,
    val openingMessage: SmsMessageRow?,
    val threadReplyAllowed: Boolean?,
    val threadSelectionMode: Boolean,
    val selectedMessageIds: Set<Long>,
    val threadActionRunning: Boolean,
    val threadReadMetadata: ThreadReadMetadata?,
)

@Composable
internal fun MessageList(
    current: State<SmsUiState>,
    thread: SmsRoute.Thread,
    request: ThreadOptions?,
    messages: LazyPagingItems<SmsMessageRow>,
    listState: LazyListState,
    contacts: SmsContacts?,
    textCache: SmsTextCache,
    dateContext: SmsDateContext,
    visual: ConversationStyle,
    defaultTextScale: Float,
    onAction: (SmsAction) -> Unit,
) {
    val state by remember(current) {
        derivedStateOf(structuralEqualityPolicy()) {
            val value = current.value
            ThreadContent(
                value.access, value.threadQuery, value.openingMessage, value.threadReplyAllowed,
                value.threadSelectionMode, value.selectedMessageIds, value.threadActionRunning, value.threadReadMetadata,
            )
        }
    }
    val target = thread.searchMatch?.takeIf { request?.query?.isBlank() == true }
    val positionRequest = thread.positionRequest.takeIf { target != null }
    var completedPosition by rememberSaveable { mutableStateOf<String?>(null) }
    val positioned = positionRequest == null || completedPosition == positionRequest
    LaunchedEffect(positionRequest, target, messages, listState) {
        if (target != null && !positioned) {
            val index = snapshotFlow {
                if (messages.loadState.refresh !is LoadState.NotLoading) null else {
                    val page = messages.itemSnapshotList.items
                    if (page.isEmpty()) -1 else {
                        val match = page.indexOfFirst { it.smsKey == target }.coerceAtLeast(0)
                        match + if (messages.loadState.prepend is LoadState.Error) 1 else 0
                    }
                }
            }.filterNotNull().first()
            if (index >= 0 && (listState.firstVisibleItemIndex != index || listState.firstVisibleItemScrollOffset != 0)) {
                listState.requestScrollToItem(index)
            }
            completedPosition = positionRequest
        }
    }
    var showSearch by rememberSaveable(thread.id) { mutableStateOf(false) }
    val searching = showSearch || state.threadQuery.isNotEmpty()
    val keyboard = LocalSoftwareKeyboardController.current
    val closeSearch = {
        keyboard?.hide()
        showSearch = false
        onAction(SmsAction.Search(""))
    }
    BackHandler(searching && !state.threadSelectionMode, onBack = closeSearch)
    BackHandler(state.threadSelectionMode) { onAction(SmsAction.ExitThreadSelection) }
    val page = messages.itemSnapshotList
    val messageCount = page.size
    val refresh = messages.loadState.refresh
    val openingMessage = state.openingMessage?.takeIf { it.threadId == thread.id && state.threadQuery.isBlank() }
    val preview = openingMessage?.takeIf { messageCount == 0 && refresh !is LoadState.NotLoading }
    val canReplyToAddress = remember(thread.address) { thread.address.isBlank() || smsDestination(thread.address) != null }
    val showComposer = !thread.spam && state.access.canSend && !state.threadSelectionMode &&
        state.threadReplyAllowed != false && canReplyToAddress
    val waitingForReply = showComposer && state.threadReplyAllowed == null && openingMessage == null
    if (openingMessage != null && refresh is LoadState.NotLoading) {
        LaunchedEffect(openingMessage.id) { onAction(SmsAction.ThreadHistoryLoaded(openingMessage.id)) }
    }
    val appearance = visual.appearance
    val scheme = MaterialTheme.colorScheme
    val palette = chatPalette()
    val footerColor = visual.background?.let { readableColor(Color(it), palette.metadata) } ?: palette.metadata
    val backplate = palette.background.takeIf { visual.photo != null }
    val paneColor = visual.background?.let(::Color) ?: when (appearance) {
        ThreadAppearance.Default -> null
        ThreadAppearance.Calm -> scheme.surfaceContainerLow
        ThreadAppearance.Contrast -> scheme.surfaceContainer
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Column(Modifier.fillMaxWidth()) {
            AnimatedPage(state.threadSelectionMode, Modifier.fillMaxWidth()) { selecting ->
                if (selecting) {
                    ThreadSelectionBar(current, thread, onAction)
                } else {
                    ConversationHeaderColor(visual.header) {
                        ThreadHeader(
                            thread, contacts, current, searching,
                            { if (searching) closeSearch() else showSearch = true }, onAction,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().animateContentSize(tween(AppMotion.layoutMillis, easing = AppMotion.standard))) {
                if (state.access.read && searching && !state.threadSelectionMode) {
                    MessageSearchField(
                        state.threadQuery,
                        { onAction(SmsAction.Search(it)) },
                        modifier = Modifier.padding(top = Space.small).fillMaxWidth(),
                        onClose = closeSearch,
                        autoFocus = showSearch,
                    )
                }
            }
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().roundedMessagePane(visual)
                .then(paneColor?.let { Modifier.background(it) } ?: Modifier),
        ) {
            ConversationWallpaper(visual, Modifier.matchParentSize())
            when {
                !state.access.read -> SmsAccessPanel(state.access, onAction)
                messageCount == 0 && refresh is LoadState.Error && preview == null -> ErrorRow(messages::retry)
                waitingForReply -> Unit
                preview == null && messageCount == 0 && refresh is LoadState.Loading -> Unit
                preview == null && messageCount == 0 -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                ) {
                    item("empty", "empty") {
                        val hasQuery = state.threadQuery.isNotBlank()
                        EmptyState(
                            icon = when {
                                hasQuery -> R.drawable.ic_search
                                thread.spam -> R.drawable.ic_spam
                                else -> R.drawable.ic_inbox
                            },
                            title = stringResource(
                                when {
                                    hasQuery -> R.string.sms_no_matches
                                    thread.spam -> R.string.spam_empty_title
                                    else -> R.string.sms_thread_empty
                                },
                            ),
                            description = if (hasQuery) stringResource(R.string.sms_search_hint) else null,
                            actionLabel = R.string.sms_close_search,
                            onAction = if (hasQuery) closeSearch else null,
                        )
                    }
                }
                else -> {
                    ConversationHistory(
                        messages, listState, thread, request, preview, dateContext,
                        positioned, showComposer, visual, defaultTextScale,
                        state.selectedMessageIds.takeIf { state.threadSelectionMode }, !state.threadActionRunning,
                        state.access.held && !state.threadActionRunning,
                        footerColor, backplate, textCache, state.threadReadMetadata?.takeIf { it.request == request }?.settled.orEmpty(), onAction,
                    )
                    if (preview == null && (target == null || positioned)) {
                        ConversationScrollDate(listState, messages, dateContext, Modifier.align(Alignment.TopCenter))
                    }
                }
            }
        }
        if (showComposer) {
            ComposeControls(
                current, onAction, editRecipient = false, sendAllowed = state.threadReplyAllowed == true,
                customColor = visual.composer?.let(::Color),
            )
        }
    }
}

@Composable
private fun ConversationHistory(
    messages: LazyPagingItems<SmsMessageRow>,
    listState: LazyListState,
    thread: SmsRoute.Thread,
    request: ThreadOptions?,
    preview: SmsMessageRow?,
    dateContext: SmsDateContext,
    historyPositioned: Boolean,
    showComposer: Boolean,
    visual: ConversationStyle,
    defaultTextScale: Float,
    selectedIds: Set<Long>?,
    spamActionEnabled: Boolean,
    deleteEnabled: Boolean,
    footerColor: Color,
    backplate: Color?,
    textCache: SmsTextCache,
    confirmedReads: Set<SmsKey>,
    onAction: (SmsAction) -> Unit,
) {
    val page = messages.itemSnapshotList
    val duplicates = remember(page.items) { duplicateRowIndices(page.items, SmsMessageRow::id) }
    val messageCount = page.size
    val dateLocale = LocalAppDateLocale.current
    val rtlDate = dateLocale.language == AppLanguage.Persian.tag
    val dayLabels = rememberSmsDayLabels(dateContext, detailed = true)
    val dateTextStyle = MaterialTheme.typography.labelMedium
    val dateDirection = if (rtlDate) TextDirection.Rtl else TextDirection.Ltr
    val headerStyle = remember(dateTextStyle, dateDirection) { dateTextStyle.copy(textDirection = dateDirection) }
    val clipboard = rememberMessageClipboard()
    val timeLabel = rememberMessageTimeLabel(dateContext.zone)
    val incomingOnStart = LocalAppLocale.current.language != AppLanguage.Persian.tag
    val textScale = visual.textScale ?: defaultTextScale
    var fullMessage by remember(thread.id) { mutableStateOf<SmsMessageRow?>(null) }
    fullMessage?.let { message ->
        FullMessageReader(message, textCache, textScale, dateContext, clipboard) { fullMessage = null }
    }
    val incomingColors = conversationBubbleColors(visual, incoming = true)
    val outgoingColors = conversationBubbleColors(visual, incoming = false)
    val startShape = remember(visual.radius) { messageBubbleShape(true, visual.radius) }
    val endShape = remember(visual.radius) { messageBubbleShape(false, visual.radius) }
    val revealSpec = remember { tween<Float>(AppMotion.feedbackMillis, easing = AppMotion.standard) }
    if (historyPositioned && preview == null && selectedIds == null && request != null) {
        ObserveVisibleMessages(request, messages, listState, confirmedReads, onAction)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(visual.spacing.dp, Alignment.Bottom),
        contentPadding = PaddingValues(
            start = visual.messageSideInset, end = visual.messageSideInset,
            top = Space.small, bottom = if (showComposer) 20.dp else Space.small,
        ),
    ) {
        if (preview == null) pagingBoundary(messages, newer = true)
        items(
            if (preview != null) 1 else messageCount,
            key = { index ->
                if (preview == null && index in duplicates) "message-duplicate-$index"
                else (preview ?: page[index])?.id ?: "placeholder-$index"
            },
            contentType = { index -> (preview ?: page[index])?.delivery == SmsDelivery.Received },
        ) { index ->
            val message = preview ?: if (messages.itemSnapshotList === page) messages[index] else page[index]
            if (message == null || preview == null && index in duplicates) return@items
            val older = if (preview == null && index + 1 < messageCount) page[index + 1]?.date else null
            val day = remember(dayLabels, message.date) { dayLabels.day(message.date) }
            val startsDay = if (older == null) preview != null || messages.loadState.append.endOfPaginationReached
            else day != remember(dayLabels, older) { dayLabels.day(older) }
            val received = message.delivery == SmsDelivery.Received
            val time = remember(message.date, timeLabel) { timeLabel(message.date) }
            Column(
                Modifier.animateItem(fadeInSpec = revealSpec, placementSpec = null, fadeOutSpec = null),
            ) {
                if (startsDay) {
                    val date = remember(dayLabels, day) { dayLabels.label(day) }
                    Box(Modifier.fillMaxWidth().padding(vertical = Space.medium), contentAlignment = Alignment.Center) {
                        Text(
                            date,
                            modifier = Modifier.then(metadataBackplate(backplate)).semantics { heading() },
                            style = headerStyle,
                            textAlign = TextAlign.Center,
                            color = footerColor,
                        )
                    }
                }
                MessageBubble(
                    message, thread.spam, onAction, clipboard, time, textCache,
                    alignToStart = received == incomingOnStart,
                    textScale = textScale,
                    bubble = if (received) incomingColors else outgoingColors,
                    shape = if (received == incomingOnStart) startShape else endShape,
                    stampColor = footerColor,
                    stampBackground = backplate,
                    selectedForAction = selectedIds?.contains(message.id),
                    spamActionEnabled = spamActionEnabled,
                    deleteEnabled = deleteEnabled,
                    onOpenFullMessage = { fullMessage = message },
                )
            }
        }
        if (preview == null) {
            pagingBoundary(messages, newer = false)
        } else if (messages.loadState.refresh is LoadState.Error) {
            item("opening-retry", "retry") { ErrorRow(messages::retry) }
        }
    }
}

@Composable
private fun ConversationScrollDate(
    listState: LazyListState,
    messages: LazyPagingItems<SmsMessageRow>,
    dateContext: SmsDateContext,
    modifier: Modifier = Modifier,
) {
    val labels = rememberSmsDayLabels(dateContext)
    val topTimestamp = remember(listState, messages) {
        derivedStateOf {
            if (!listState.isScrollInProgress) null else {
                var highestIndex = -1
                var messageId: Long? = null
                for (item in listState.layoutInfo.visibleItemsInfo) {
                    val id = item.key as? Long ?: continue
                    if (item.index > highestIndex) {
                        highestIndex = item.index
                        messageId = id
                    }
                }
                val page = messages.itemSnapshotList.items
                val loadState = messages.loadState
                val prependRow = if (loadState.prepend is LoadState.Error) 1 else 0
                val retryRow = if (loadState.refresh is LoadState.Error && page.isNotEmpty()) 1 else 0
                messageId?.let { id ->
                    val row = page.getOrNull(highestIndex - prependRow - retryRow)
                    (row?.takeIf { it.id == id } ?: page.firstOrNull { it.id == id })?.date
                }
            }
        }
    }
    val topDay by remember(topTimestamp, labels) {
        derivedStateOf(androidx.compose.runtime.structuralEqualityPolicy()) { topTimestamp.value?.let(labels::day) }
    }
    val day = topDay ?: return
    val label = remember(labels, day) { labels.label(day) }
    Text(
        label,
        modifier = modifier.padding(top = Space.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
            .padding(horizontal = Space.compact, vertical = Space.tiny),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelMedium,
    )
}
