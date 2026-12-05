package org.persiansms.app.feature.sms

import android.content.ClipboardManager
import android.icu.text.DateFormat as LocalizedDateFormat
import android.icu.util.Calendar
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.BuildConfig
import org.persiansms.app.diagnostics.performance.PerfList
import org.persiansms.app.diagnostics.performance.perfRecordingEnabled
import org.persiansms.app.diagnostics.performance.perfUi
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.EmptyState
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.ThreadAppearance
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.LocalAppDateLocale
import org.persiansms.app.design.chatPalette
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space
import org.persiansms.app.sms.classification.AuthenticationDetector
import org.persiansms.app.sms.copySensitive
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsKey
import org.persiansms.app.sms.key as smsKey
import org.persiansms.app.sms.smsDestination
import java.util.Date

@Composable
internal fun MessageList(
    state: SmsUiState,
    thread: SmsRoute.Thread,
    messages: LazyPagingItems<SmsMessageRow>,
    listState: LazyListState,
    contacts: SmsContacts?,
    textCache: SmsTextCache,
    visual: ConversationStyle,
    defaultTextScale: Float,
    onAction: (SmsAction) -> Unit,
) {
    val contact = contactFor(thread.address, contacts, state.access.contacts, state.contactRevision)
    val pagingQuery = remember(state.threadQuery) { pagingSearchQuery(state.threadQuery) }
    val target = thread.searchMatch?.takeIf { pagingQuery.isBlank() }
    var positioned by remember(thread.id, target?.id) { mutableStateOf(false) }
    LaunchedEffect(thread.id, target, pagingQuery, messages, listState) {
        if (target != null && !positioned) {
            val index = snapshotFlow {
                val page = messages.itemSnapshotList.items
                val first = page.firstOrNull()
                if (messages.loadState.refresh !is LoadState.NotLoading || first?.threadId != thread.id ||
                    first.threadQuery != pagingQuery
                ) {
                    null
                } else {
                    val match = page.indexOfFirst { it.id == target.id }.coerceAtLeast(0)
                    match + if (messages.loadState.prepend is LoadState.Error) 1 else 0
                }
            }.filterNotNull().first()
            if (listState.firstVisibleItemIndex != index || listState.firstVisibleItemScrollOffset != 0) {
                listState.requestScrollToItem(index)
            }
            positioned = true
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
    val staleMessages = page.items.firstOrNull()?.let { it.threadId != thread.id || it.threadQuery != pagingQuery } == true
    val openingMessage = state.openingMessage?.takeIf { it.threadId == thread.id && state.threadQuery.isBlank() }
    val preview = openingMessage?.takeIf { staleMessages || messageCount == 0 }
    if (BuildConfig.DEBUG && perfRecordingEnabled()) {
        val name = if (thread.spam) "archive_thread" else "thread"
        PerfList(
            if (state.threadQuery.isBlank()) name else name + "_search", listState, messages,
            !staleMessages && messages.loadState.refresh is LoadState.NotLoading, SmsMessageRow::id,
        )
    }
    val canReplyToAddress = remember(thread.address) { thread.address.isBlank() || smsDestination(thread.address) != null }
    val showComposer = !thread.spam && state.access.canSend && !state.threadSelectionMode &&
        state.threadReplyAllowed != false && canReplyToAddress
    val waitingForReply = showComposer && state.threadReplyAllowed == null && openingMessage == null
    if (openingMessage != null && !staleMessages && messageCount > 0) {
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
                    ThreadSelectionBar(state, thread, onAction)
                } else {
                    ConversationHeaderColor(visual.header) {
                        ThreadHeader(
                            thread, contact, state, searching,
                            { if (searching) closeSearch() else showSearch = true }, onAction,
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().animateContentSize(tween(AppMotion.layoutMillis, easing = AppMotion.standard))) {
                if (state.access.read && searching && !state.threadSelectionMode) {
                    MessageSearchField(
                        state.threadQuery,
                        onAction,
                        modifier = Modifier.padding(top = Space.small),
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
                waitingForReply -> Unit
                preview == null && (staleMessages || messageCount == 0 && messages.loadState.refresh is LoadState.Loading) -> Unit
                preview == null && messageCount == 0 && messages.loadState.refresh is LoadState.Error -> ErrorRow(messages::retry)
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
                        messages, listState, thread, pagingQuery, preview, !staleMessages,
                        target == null || positioned, showComposer, visual, defaultTextScale,
                        state.selectedMessageIds.takeIf { state.threadSelectionMode }, !state.threadActionRunning,
                        footerColor, backplate, textCache, onAction,
                    )
                    if (preview == null && (target == null || positioned)) {
                        ConversationScrollDate(listState, messages, Modifier.align(Alignment.TopCenter))
                    }
                }
            }
        }
        if (showComposer) {
            ComposeControls(
                state, onAction, editRecipient = false, sendAllowed = state.threadReplyAllowed == true,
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
    query: String,
    preview: SmsMessageRow?,
    currentThread: Boolean,
    historyPositioned: Boolean,
    showComposer: Boolean,
    visual: ConversationStyle,
    defaultTextScale: Float,
    selectedIds: Set<Long>?,
    spamActionEnabled: Boolean,
    footerColor: Color,
    backplate: Color?,
    textCache: SmsTextCache,
    onAction: (SmsAction) -> Unit,
) {
    val page = messages.itemSnapshotList
    val duplicates = remember(page.items) { duplicateRowIndices(page.items, SmsMessageRow::id) }
    val messageCount = page.size
    val dateLocale = LocalAppDateLocale.current
    val rtlDate = dateLocale.language == AppLanguage.Persian.tag
    val calendar = remember(dateLocale) { Calendar.getInstance(dateLocale) }
    val days = remember(calendar) { LruCache<Long, Int>(96) }
    calendar.timeInMillis = System.currentTimeMillis()
    val currentYear = calendar.get(Calendar.YEAR)
    val dayWithoutYear = rememberSmsDateFormatter("MMMMEEEEd", "EEEE، d MMMM")
    val dayWithYear = rememberSmsDateFormatter("yMMMMEEEEd", "EEEE، d MMMM y")
    val dateTextStyle = MaterialTheme.typography.labelMedium
    val dateDirection = if (rtlDate) TextDirection.Rtl else TextDirection.Ltr
    val headerStyle = remember(dateTextStyle, dateDirection) { dateTextStyle.copy(textDirection = dateDirection) }
    val clipboard = rememberMessageClipboard()
    val clockFormatter = rememberMessageClock()
    val timeLabels = remember(clockFormatter) { LruCache<Long, String>(96) }
    val incomingOnStart = LocalAppLocale.current.language != AppLanguage.Persian.tag
    val textScale = visual.textScale ?: defaultTextScale
    val incomingColors = conversationBubbleColors(visual, incoming = true)
    val outgoingColors = conversationBubbleColors(visual, incoming = false)
    val startShape = remember(visual.radius) { messageBubbleShape(true, visual.radius) }
    val endShape = remember(visual.radius) { messageBubbleShape(false, visual.radius) }
    val revealSpec = remember { tween<Float>(AppMotion.feedbackMillis, easing = AppMotion.standard) }
    if (historyPositioned && preview == null && selectedIds == null) {
        ObserveVisibleMessages(thread.id, query, messages, listState, onAction)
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
            val startsDay = if (older == null) preview != null || messages.loadState.append.endOfPaginationReached else
                remember(days, message.date, older) {
                    smsJulianDay(calendar, days, message.date) != smsJulianDay(calendar, days, older)
                }
            val received = message.delivery == SmsDelivery.Received
            val time = remember(message.date, timeLabels) {
                timeLabels[message.date] ?: clockFormatter.format(Date(message.date)).also {
                    timeLabels.put(message.date, it)
                }
            }
            Column(
                Modifier.animateItem(fadeInSpec = revealSpec, placementSpec = null, fadeOutSpec = null),
            ) {
                if (startsDay) {
                    val date = remember(message.date, currentYear, calendar, dayWithoutYear, dayWithYear) {
                        calendar.timeInMillis = message.date
                        val formatter = if (calendar.get(Calendar.YEAR) == currentYear) dayWithoutYear else dayWithYear
                        formatter.format(Date(message.date))
                    }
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
                )
            }
        }
        if (preview == null) {
            pagingBoundary(messages, newer = false)
        } else if (currentThread && messages.loadState.refresh is LoadState.Error) {
            item("opening-retry", "retry") { ErrorRow(messages::retry) }
        }
    }
}

@Composable
private fun ConversationScrollDate(
    listState: LazyListState,
    messages: LazyPagingItems<SmsMessageRow>,
    modifier: Modifier = Modifier,
) {
    val locale = LocalAppDateLocale.current
    val calendar = remember(locale) { Calendar.getInstance(locale) }
    val shortDate = rememberSmsDateFormatter("MMMd")
    val fullDate = rememberSmsDateFormatter("yMMMd")
    val topTimestamp by remember(listState, messages) {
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
    val timestamp = topTimestamp ?: return
    val currentYear = calendar.apply { timeInMillis = System.currentTimeMillis() }.get(Calendar.YEAR)
    val label = remember(timestamp, currentYear, calendar, shortDate, fullDate) {
        calendar.timeInMillis = timestamp
        val formatter = if (calendar.get(Calendar.YEAR) == currentYear) shortDate else fullDate
        formatter.format(Date(timestamp))
    }
    Text(
        label,
        modifier = modifier.padding(top = Space.small)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
            .padding(horizontal = Space.compact, vertical = Space.tiny),
        color = MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelMedium,
    )
}

@Composable
private fun MessageBubble(
    message: SmsMessageRow,
    spam: Boolean,
    onAction: (SmsAction) -> Unit,
    clipboard: ClipboardManager?,
    time: String,
    textCache: SmsTextCache,
    alignToStart: Boolean,
    textScale: Float = 1f,
    bubble: BubbleColors,
    shape: RoundedCornerShape,
    stampColor: Color,
    stampBackground: Color?,
    selectedForAction: Boolean? = null,
    spamActionEnabled: Boolean = true,
) {
    val actions = stringResource(R.string.sms_message_actions)
    val clipLabel = stringResource(R.string.sms_clip_label)
    var menu by remember(message.id) { mutableStateOf<Boolean?>(null) }
    var confirmRetry by rememberSaveable(message.id) { mutableStateOf(false) }
    val incoming = message.delivery == SmsDelivery.Received
    val selection = if (selectedForAction == null) Modifier else Modifier.selectable(selectedForAction) {
        onAction(SmsAction.SelectThreadMessage(message.threadId, message.id))
    }
    Row(
        Modifier.perfUi("message_bubble", message.body.length).fillMaxWidth().then(selection),
        horizontalArrangement = Arrangement.spacedBy(Space.tiny, if (alignToStart) Alignment.Start else Alignment.End),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (selectedForAction != null) SmsSelectionMark(
            checked = selectedForAction,
            enabled = true,
            modifier = Modifier.align(Alignment.CenterVertically).padding(horizontal = Space.small),
        )
        if (!alignToStart) MessageStampLabel(time, message.delivery, Modifier.weight(0.24f, fill = false), stampColor, stampBackground)
        Surface(
            modifier = Modifier.weight(0.74f, fill = false),
            color = bubble.background,
            contentColor = bubble.content,
            shape = shape,
        ) {
            Box {
                SmsBubbleText(
                    message, textCache, textScale,
                    if (selectedForAction == null) bubble.link else Color.Unspecified,
                    (if (selectedForAction == null) Modifier.combinedClickable(
                        onLongClickLabel = actions,
                        onLongClick = { menu = true },
                        onClick = { menu = true },
                    ) else Modifier).padding(horizontal = Space.compact, vertical = Space.small),
                )
                if (menu != null) AppDropdownMenu(expanded = menu == true && selectedForAction == null, onDismissRequest = { menu = false }) {
                    if (!spam && (message.delivery == SmsDelivery.Failed || message.delivery == SmsDelivery.DeliveryFailed)) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sms_resend)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_resend), contentDescription = null) },
                            onClick = {
                                menu = false
                                confirmRetry = true
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sms_copy_message)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_copy), contentDescription = null) },
                        onClick = { menu = false; clipboard?.copySensitive(clipLabel, message.body) },
                    )
                    if (menu == true && incoming) {
                        val authCode by produceState<String?>(null, message.body) {
                            value = withContext(Dispatchers.Default) { AuthenticationDetector.codeForCopy(message.body) }
                        }
                        authCode?.let { code ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sms_copy_otp)) },
                                leadingIcon = { Icon(painterResource(R.drawable.ic_lock), contentDescription = null) },
                                onClick = { menu = false; clipboard?.copySensitive(clipLabel, code) },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.diagnostics_report_classification)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_flag), contentDescription = null) },
                            onClick = { menu = false; onAction(SmsAction.ReportClassification(message, archived = spam)) },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(if (spam) R.string.sms_not_spam else R.string.sms_move_to_spam)) },
                        leadingIcon = { Icon(painterResource(if (spam) R.drawable.ic_inbox else R.drawable.ic_spam), null) },
                        enabled = spamActionEnabled,
                        onClick = { menu = false; onAction(SmsAction.ChangeMessageSpam(message.threadId, message.id)) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sms_thread_select_messages)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_select), null) },
                        enabled = spamActionEnabled,
                        onClick = { menu = false; onAction(SmsAction.SelectThreadMessage(message.threadId, message.id)) },
                    )
                }
            }
        }
        if (alignToStart) MessageStampLabel(time, message.delivery, Modifier.weight(0.24f, fill = false), stampColor, stampBackground)
    }
    if (confirmRetry && selectedForAction == null) {
        AppAlertDialog(
            onDismissRequest = { confirmRetry = false },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.sms_resend)) },
            text = { Text(stringResource(R.string.sms_resend_description)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRetry = false
                    onAction(SmsAction.RetryFailedSms(message))
                }) { Text(stringResource(R.string.sms_resend)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRetry = false }) { Text(stringResource(R.string.sms_cancel_send)) }
            },
        )
    }
}

internal fun messageBubbleShape(leading: Boolean, radius: Int = 20) = RoundedCornerShape(
    topStart = radius.dp,
    topEnd = radius.dp,
    bottomStart = if (leading) (radius * 0.3f).dp else radius.dp,
    bottomEnd = if (leading) radius.dp else (radius * 0.3f).dp,
)

@Composable
internal fun SmsBubbleText(
    message: SmsMessageRow,
    cache: SmsTextCache,
    textScale: Float,
    linkColor: Color,
    modifier: Modifier = Modifier,
) {
    val annotated = smsBodyText(message, cache, linkColor)
    if (annotated != null) {
        SmsBubbleText(annotated, textScale, modifier)
    } else {
        Text(
            message.body,
            modifier = modifier.perfUi("message_text", message.body.length),
            style = smsBubbleTextStyle(textScale),
            textAlign = TextAlign.Start,
        )
    }
}

@Composable
private fun smsBubbleTextStyle(textScale: Float): androidx.compose.ui.text.TextStyle {
    val style = MaterialTheme.typography.bodyLarge
    return remember(style, textScale) { style.copy(fontSize = style.fontSize * textScale, lineHeight = 26.sp * textScale) }
}

@Composable
internal fun SmsBubbleText(body: AnnotatedString, textScale: Float, modifier: Modifier = Modifier) {
    Text(
        body,
        modifier = modifier.perfUi("message_text", body.length),
        style = smsBubbleTextStyle(textScale),
        textAlign = TextAlign.Start,
    )
}

@Composable
internal fun MessageStamp(
    message: SmsMessageRow, formatter: LocalizedDateFormat, modifier: Modifier = Modifier,
    color: Color = Color.Unspecified, background: Color? = null,
) {
    val time = remember(message.date, formatter) { formatter.format(Date(message.date)) }
    MessageStampLabel(time, message.delivery, modifier, color, background)
}

@Composable
private fun MessageStampLabel(time: String, delivery: SmsDelivery, modifier: Modifier, color: Color, background: Color?) {
    val stamp = modifier.then(metadataBackplate(background)).padding(horizontal = 2.dp, vertical = Space.tiny)
    val textColor = if (color == Color.Unspecified) chatPalette().metadata else color
    val bodySmall = MaterialTheme.typography.bodySmall
    val style = remember(bodySmall) { bodySmall.copy(lineHeight = 18.sp) }
    val label = deliveryLabel(delivery)
    if (label == null) {
        Text(time, modifier = stamp, style = style, color = textColor)
    } else {
        Column(stamp) {
            Text(time, style = style, color = textColor)
            Text(stringResource(label), style = style, color = textColor)
        }
    }
}

private fun metadataBackplate(color: Color?): Modifier =
    if (color == null) Modifier else Modifier.background(color, CircleShape).padding(horizontal = Space.tiny)

private data class VisibleMessages(
    val newest: SmsKey?,
    val viewportReady: Boolean,
    val atStart: Boolean,
    val scrolling: Boolean,
    val unread: List<Long>,
)

@Composable
private fun ObserveVisibleMessages(
    threadId: Long,
    query: String,
    messages: LazyPagingItems<SmsMessageRow>,
    list: LazyListState,
    onAction: (SmsAction) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val dispatch by rememberUpdatedState(onAction)
    LaunchedEffect(lifecycle, threadId, query, messages, list) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastUnread = emptyList<Long>()
            var previousNewest: SmsKey? = null
            var followedNewest = false
            var followScroll: Job? = null
            snapshotFlow {
                val page = messages.itemSnapshotList.items
                val prependRow = if (messages.loadState.prepend is LoadState.Error) 1 else 0
                val retryRow = if (messages.loadState.refresh is LoadState.Error && page.isNotEmpty()) 1 else 0
                val layout = list.layoutInfo
                val firstPlaced = layout.visibleItemsInfo.firstOrNull { it.key is Long }
                val viewportReady = messages.loadState.refresh is LoadState.NotLoading &&
                    firstPlaced != null && page.getOrNull(firstPlaced.index - prependRow - retryRow)?.id == firstPlaced.key
                var unread: MutableList<Long>? = null
                for (item in layout.visibleItemsInfo) {
                    val index = item.index - prependRow - retryRow
                    val row = page.getOrNull(index) ?: continue
                    if (row.id != item.key || row.read || row.delivery != SmsDelivery.Received) continue
                    val pending = unread ?: ArrayList<Long>().also { unread = it }
                    pending.add(row.id)
                }
                VisibleMessages(
                    newest = page.firstOrNull()?.smsKey?.takeIf {
                        query.isBlank() && messages.loadState.prepend.endOfPaginationReached
                    },
                    viewportReady = viewportReady,
                    atStart = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0,
                    scrolling = list.isScrollInProgress,
                    unread = unread.orEmpty(),
                )
            }.collect { (newest, viewportReady, atStart, scrolling, unread) ->
                if (unread != lastUnread) {
                    val fresh = unread.filterNot(lastUnread::contains)
                    lastUnread = unread
                    if (fresh.isNotEmpty()) dispatch(SmsAction.MessagesVisible(threadId, fresh))
                }
                if (viewportReady) {
                    val before = previousNewest
                    if (followedNewest && !atStart && !scrolling && newest != null && before != null &&
                        (newest.date > before.date || newest.date == before.date && newest.id > before.id)
                    ) {
                        followScroll = launch { list.animateScrollToItem(0) }
                    } else if (followScroll?.isActive != true) {
                        followedNewest = newest != null && atStart
                    }
                    previousNewest = newest
                }
            }
        }
    }
}

private fun deliveryLabel(delivery: SmsDelivery): Int? = when (delivery) {
    SmsDelivery.Received, SmsDelivery.Draft, SmsDelivery.Sent, SmsDelivery.DeliveryPending, SmsDelivery.Delivered -> null
    SmsDelivery.Sending -> R.string.sms_sending
    SmsDelivery.Failed -> R.string.sms_failed
    SmsDelivery.DeliveryFailed -> R.string.sms_delivery_failed
}
