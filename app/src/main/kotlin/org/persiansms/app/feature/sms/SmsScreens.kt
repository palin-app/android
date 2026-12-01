package org.persiansms.app.feature.sms

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.icu.text.DateFormat as LocalizedDateFormat
import android.icu.util.Calendar
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.data.ThreadAppearance
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.design.LocalAppDateLocale
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.MessageEmptyState
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.ScreenLoading
import org.persiansms.app.design.Space
import org.persiansms.app.design.UnicodeTextField
import org.persiansms.app.design.vazirmatn
import org.persiansms.app.sms.AuthenticationDetector
import org.persiansms.app.sms.copySensitive
import org.persiansms.app.sms.SmsContact
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.SmsKey
import org.persiansms.app.sms.key as smsKey
import java.text.NumberFormat
import java.util.Date

@Composable
internal fun SmsInboxScreen(
    state: SmsUiState,
    contacts: SmsContacts?,
    inboxPages: Flow<PagingData<SmsConversation>>,
    threadPages: Flow<PagingData<SmsMessageRow>>,
    menu: List<SmsMenuItem>,
    defaultTextScale: Float,
    onAction: (SmsAction) -> Unit,
    spam: Boolean = false,
) {
    val route = state.route.takeIf {
        when (it) {
            is SmsRoute.Thread -> it.spam == spam
            else -> !spam
        }
    } ?: SmsRoute.Inbox
    val query = if (spam) state.spamQuery else state.query
    val individual = spam && state.spamByMessage
    val inboxScroll = rememberLazyListState()
    val conversations = inboxPages.collectAsLazyPagingItems()
    val scope = rememberCoroutineScope()
    val startRequest = if (spam) state.spamStartRequest else state.inboxStartRequest
    var returnPosition by remember(query, state.inboxFilters, startRequest, individual) {
        mutableStateOf<ConversationScrollPosition?>(null)
    }
    val textCache = remember(state.access.read) { SmsTextCache() }
    val threadId = when (route) {
        is SmsRoute.Thread -> route.id
        is SmsRoute.Composer -> route.parent?.id
        else -> null
    }
    val threadScroll = key(threadId) { rememberLazyListState() }
    ResetListOnChange(inboxScroll, "${state.inboxFilters}:$query:$startRequest:$individual")
    ResetListOnChange(threadScroll, "${state.sentMessageId}:${state.threadQuery}")
    BackHandler(route != SmsRoute.Inbox) { onAction(SmsAction.Back) }
    ScreenLoading(!spam && state.sending, label = R.string.sms_sending)
    ScreenLoading(!spam && state.preparingMms, label = R.string.mms_preparing_image)
    when (route) {
        SmsRoute.Inbox -> Box(Modifier.fillMaxSize()) {
            val outdated = (if (conversations.itemCount > 0) conversations.peek(0) else null)?.let {
                it.searchQuery != query || it.filters != state.inboxFilters || it.individual != individual
            } == true
            val waitingForSearch = state.access.read && (
                state.inboxPreferences == null || !state.simsLoaded ||
                    outdated || conversations.itemCount == 0 &&
                    query.isNotBlank() && conversations.loadState.refresh is LoadState.Loading
            )
            LaunchedEffect(returnPosition, waitingForSearch) {
                val position = returnPosition ?: return@LaunchedEffect
                if (waitingForSearch) return@LaunchedEffect
                val index = snapshotFlow {
                    if (conversations.loadState.refresh is LoadState.Loading) null
                    else conversations.itemSnapshotList.items.indexOfFirst { it.listId == position.id }
                }.filterNotNull().first()
                if (index >= 0) {
                    val retryRows = listOf(conversations.loadState.refresh, conversations.loadState.prepend)
                        .count { it is LoadState.Error }
                    inboxScroll.requestScrollToItem(index + 2 + retryRows, position.offset)
                }
                returnPosition = null
            }
            ConversationList(
                state, conversations, contacts, menu, inboxScroll, textCache, waitingForSearch, spam, query, defaultTextScale,
            ) { action ->
                if (action is SmsAction.OpenThread) {
                    val index = inboxScroll.firstVisibleItemIndex
                    val anchor = inboxScroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.key as? Long
                    returnPosition = anchor?.let { ConversationScrollPosition(it, inboxScroll.firstVisibleItemScrollOffset) }
                }
                onAction(action)
            }
            val scrolled by remember(inboxScroll) {
                derivedStateOf { inboxScroll.firstVisibleItemIndex > 0 || inboxScroll.firstVisibleItemScrollOffset > 0 }
            }
            val hasEarlierPages = !conversations.loadState.prepend.endOfPaginationReached
            if (state.access.read && conversations.itemCount > 0 && !waitingForSearch &&
                state.inboxSelection.isEmpty() && (scrolled || hasEarlierPages)
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        returnPosition = null
                        if (hasEarlierPages) {
                            inboxScroll.requestScrollToItem(0)
                            onAction(SmsAction.JumpToConversationStart(spam))
                        } else {
                            scope.launch { inboxScroll.animateScrollToItem(0) }
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomStart).padding(end = Space.medium, bottom = Space.small),
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_chevron_down),
                        contentDescription = stringResource(R.string.sms_scroll_to_top),
                        modifier = Modifier.rotate(180f),
                    )
                }
            }
            ScreenLoading(state.access.read && (waitingForSearch || conversations.isLoading() || state.inboxActionRunning))
            if (!spam && state.inboxDelete.isNotEmpty()) InboxDeleteDialog(state.inboxDelete.size, onAction)
            if (!spam && state.access.canSend && state.inboxSelection.isEmpty()) {
                FloatingActionButton(
                    onClick = { onAction(SmsAction.Write) },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(start = Space.medium, bottom = Space.small),
                    shape = CircleShape,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.sms_new))
                }
            }
        }
        SmsRoute.Media -> MediaList(state, onAction)
        is SmsRoute.Thread -> key(route.id) {
            MessageList(
                state, route, threadPages.collectAsLazyPagingItems(), threadScroll, contacts,
                textCache, defaultTextScale, onAction,
            )
        }
        is SmsRoute.Composer -> Composer(state, onAction)
    }
}

private data class ConversationScrollPosition(val id: Long, val offset: Int)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ConversationList(
    state: SmsUiState,
    conversations: LazyPagingItems<SmsConversation>,
    contacts: SmsContacts?,
    menu: List<SmsMenuItem>,
    listState: LazyListState,
    textCache: SmsTextCache,
    waitingForSearch: Boolean,
    spam: Boolean,
    query: String,
    textScale: Float,
    onAction: (SmsAction) -> Unit,
) {
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var scanOpen by rememberSaveable { mutableStateOf(false) }
    val searching = searchOpen || query.isNotEmpty()
    val inboxMenu = when {
        !spam -> menu + SmsMenuItem(R.string.mms_title) { onAction(SmsAction.Media) }
        state.access.read -> listOf(
            SmsMenuItem(if (state.spamByMessage) R.string.sms_spam_show_conversations else R.string.sms_spam_show_messages) {
                onAction(SmsAction.ToggleSpamListMode)
            },
            SmsMenuItem(R.string.sms_scan_title) { scanOpen = true },
        )
        else -> emptyList()
    }
    if (scanOpen && spam && state.access.read) {
        SpamHistoryDialog(
            state.spamScan, state.restoringSpamNotices, state.restoredSpamNoticeCount,
            onDismiss = { scanOpen = false }, onAction = onAction,
        )
    }
    val closeSearch = {
        searchOpen = false
        onAction(SmsAction.Search(""))
    }
    val selecting = state.inboxSelection.isNotEmpty()
    BackHandler(searching && !selecting, onBack = closeSearch)
    BackHandler(selecting) { onAction(SmsAction.ClearInboxSelection) }

    val locale = LocalAppDateLocale.current
    val calendar = remember(locale) { Calendar.getInstance(locale) }
    val currentYear = calendar.apply { timeInMillis = System.currentTimeMillis() }.get(Calendar.YEAR)
    val shortDate = rememberSmsDateFormatter("MMMd")
    val fullDate = rememberSmsDateFormatter("yMMMd")
    val clock = rememberMessageClock()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = if (state.access.read && !selecting) 88.dp else Space.medium),
    ) {
        item(key = "inbox-heading", contentType = "heading") {
            Column(
                Modifier.fillMaxWidth().padding(bottom = Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SmsMasthead(if (spam) R.string.tab_spam else R.string.inbox_title) {
                    if (!state.access.read && inboxMenu.isNotEmpty()) SmsMenu(inboxMenu)
                }
                if (!state.access.read || !spam && (!state.access.canSend || state.access.missingSmsPermissions().isNotEmpty())) {
                    SmsAccessPanel(state, onAction)
                }
            }
        }
        if (state.access.read) {
            stickyHeader(key = "inbox-controls", contentType = "controls") {
                if (selecting) {
                    InboxSelectionToolbar(state, spam, onAction)
                } else {
                    InboxToolbar(
                        state = state,
                        menu = inboxMenu,
                        searching = searching,
                        query = query,
                        focusSearch = searchOpen,
                        onSearch = { if (searching) closeSearch() else searchOpen = true },
                        onAction = onAction,
                    )
                }
            }
        }
        when {
            waitingForSearch -> Unit
            state.access.read && conversations.itemCount == 0 && conversations.loadState.refresh is LoadState.Loading -> Unit
            state.access.read && conversations.itemCount == 0 && conversations.loadState.refresh is LoadState.Error -> item("inbox-error", "error") { ErrorRow(conversations::retry) }
            state.access.read && conversations.itemCount == 0 -> item(key = "inbox-empty", contentType = "empty") {
                when {
                    query.isNotBlank() -> MessageEmptyState(
                        icon = R.drawable.ic_search,
                        title = stringResource(R.string.sms_no_matches),
                        description = stringResource(R.string.sms_search_hint),
                    )
                    state.inboxFilters.hasRestrictions -> Text(
                        stringResource(R.string.sms_inbox_filters_empty),
                        Modifier.padding(Space.medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> MessageEmptyState(
                        icon = if (spam) R.drawable.ic_spam else R.drawable.ic_inbox,
                        title = stringResource(if (spam) R.string.spam_empty_title else R.string.inbox_empty_title),
                        description = stringResource(if (spam) R.string.spam_empty_body else R.string.inbox_empty_body),
                    )
                }
            }
            state.access.read -> {
                pagingBoundary(conversations, newer = true)
                items(
                    conversations.itemCount,
                    key = conversations.itemKey(SmsConversation::listId),
                    contentType = conversations.itemContentType { if (it.individual) "message" else "conversation" },
                ) { index ->
                    val conversation = conversations[index] ?: return@items
                    val message = conversation.latest
                    val contact = contactFor(message.address, contacts, state.access.contacts)
                    val timestamp = message.date
                    val date = remember(timestamp, currentYear, calendar, shortDate, fullDate) {
                        calendar.timeInMillis = timestamp
                        val formatter = if (calendar.get(Calendar.YEAR) == currentYear) shortDate else fullDate
                        formatter.format(Date(timestamp))
                    }
                    if (conversation.individual) {
                        SpamMessageListRow(message, contact, date, clock, textScale, textCache, !state.threadActionRunning, onAction)
                        return@items
                    }
                    val previous = if (index > 0) conversations.peek(index - 1) else null
                    val next = if (index + 1 < conversations.itemCount) conversations.peek(index + 1) else null
                    val sectionGap = previous != null && previous.pinned != conversation.pinned
                    val startsSection = sectionGap || index == 0 && conversations.loadState.prepend.endOfPaginationReached
                    val endsSection = if (next != null) {
                        next.pinned != conversation.pinned
                    } else {
                        index == conversations.itemCount - 1 && conversations.loadState.append.endOfPaginationReached
                    }
                    ConversationRow(
                        conversation = conversation,
                        contact = contact,
                        textCache = textCache,
                        date = date,
                        startsSection = startsSection,
                        endsSection = endsSection,
                        sectionGap = sectionGap,
                        state = state,
                        spam = spam,
                        onAction = onAction,
                    )
                }
                pagingBoundary(conversations, newer = false)
            }
        }
    }
}

@Composable
private fun InboxToolbar(
    state: SmsUiState,
    menu: List<SmsMenuItem>,
    searching: Boolean,
    query: String,
    focusSearch: Boolean,
    onSearch: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(bottom = Space.small),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Row(
                Modifier.padding(start = Space.small, end = Space.tiny),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(start = Space.tiny)) {
                    state.sims.firstOrNull { it.id == state.inboxFilters.sim }?.let {
                        Text(
                            stringResource(R.string.sms_sim_slot, localizedNumber(it.slot + 1)),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                InboxFilterMenu(state, onAction)
                SmsIconButton(
                    if (searching) R.drawable.ic_close else R.drawable.ic_search,
                    if (searching) R.string.sms_close_search else R.string.sms_search,
                    onSearch,
                )
                if (menu.isNotEmpty()) SmsMenu(menu)
            }
        }
        if (searching) {
            val focus = remember { FocusRequester() }
            MessageSearchField(query, onAction, filled = true, modifier = Modifier.focusRequester(focus))
            LaunchedEffect(focusSearch) {
                if (focusSearch) focus.requestFocus()
            }
        }
    }
}

private val previewWhitespace = Regex("""[\s\p{Z}\u0085]+""")
private val persianMessageRun = Regex("""\p{sc=Arabic}[\p{sc=Arabic}\p{M}\u200C\u200D]*""")
private val persianMessageStyle = SpanStyle(fontFamily = vazirmatn)

private fun AnnotatedString.Builder.appendMessageText(text: String) {
    val start = length
    append(text)
    persianMessageRun.findAll(text).forEach { match ->
        addStyle(persianMessageStyle, start + match.range.first, start + match.range.last + 1)
    }
}

private data class SmsTextKey(val body: String, val preview: Boolean, val linkColor: Color, val activeLinks: Boolean)

private class SmsTextCache : LruCache<SmsTextKey, AnnotatedString>(160) {
    override fun sizeOf(key: SmsTextKey, value: AnnotatedString): Int = maxOf(1, key.body.length / 512)
}

@Composable
private fun smsText(
    body: String,
    cache: SmsTextCache,
    preview: Boolean = false,
    linkColor: Color = Color.Unspecified,
    activeLinks: Boolean = true,
): AnnotatedString {
    val textKey = remember(body, preview, linkColor, activeLinks) { SmsTextKey(body, preview, linkColor, activeLinks) }
    return key(textKey) {
        val initial = remember(cache, textKey) { cache[textKey] ?: AnnotatedString(body) }
        val text by produceState(initial, cache) {
            value = cache[textKey] ?: withContext(Dispatchers.Default) {
                buildAnnotatedString {
                    if (preview) {
                        appendMessageText(previewWhitespace.replace(body, " ").trim())
                    } else {
                        appendMessageText(body)
                        var start = 0
                        body.splitToSequence('\n').forEach { line ->
                            val end = (start + line.length + 1).coerceAtMost(body.length)
                            if (line.any(Char::isDigit) && line.none(Char::isLetter)) {
                                addStyle(ParagraphStyle(textDirection = TextDirection.Ltr), start, end)
                            }
                            start = end
                        }
                        val linked = SpannableString(body)
                        if (linkColor != Color.Unspecified && Linkify.addLinks(linked, Linkify.WEB_URLS)) {
                            val style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                            val styles = TextLinkStyles(style = style)
                            linked.getSpans(0, linked.length, URLSpan::class.java).forEach { span ->
                                val first = linked.getSpanStart(span)
                                val last = linked.getSpanEnd(span)
                                if (activeLinks) addLink(LinkAnnotation.Url(span.url, styles), first, last)
                                else addStyle(style, first, last)
                            }
                        }
                    }
                }
            }.also { cache.put(textKey, it) }
        }
        text
    }
}

@Composable
private fun SpamMessageListRow(
    message: SmsMessageRow,
    contact: SmsContact?,
    date: String,
    clock: LocalizedDateFormat,
    textScale: Float,
    textCache: SmsTextCache,
    restoreEnabled: Boolean,
    onAction: (SmsAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = messageBubbleShape(leading = true)
    var menuOpen by remember(message.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Space.tiny, vertical = Space.compact),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SmsAvatar(contact, size = 28.dp)
            SmsIdentity(contact, message.address, Modifier.weight(1f))
            if (!message.read) {
                val unread = pluralStringResource(R.plurals.sms_unread, 1, localizedNumber(1))
                Box(
                    Modifier.size(7.dp).background(colors.tertiary, CircleShape)
                        .semantics { contentDescription = unread },
                )
            }
            Text(
                date,
                modifier = Modifier.weight(0.55f, fill = false),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
            verticalAlignment = Alignment.Bottom,
        ) {
            Surface(
                modifier = Modifier.weight(0.78f, fill = false).heightIn(min = Space.touch).clip(shape).combinedClickable(
                    onLongClickLabel = stringResource(R.string.sms_message_actions),
                    onLongClick = { menuOpen = true },
                    onClick = { onAction(SmsAction.OpenThread(message, fromSearch = true, spam = true)) },
                ),
                shape = shape,
                color = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
            ) {
                Box {
                    SmsBubbleText(
                        smsText(message.body, textCache, linkColor = colors.primary, activeLinks = false),
                        textScale,
                        Modifier.padding(horizontal = Space.medium, vertical = Space.compact),
                    )
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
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
            MessageStamp(message, clock, Modifier.weight(0.22f, fill = false))
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: SmsConversation,
    contact: SmsContact?,
    textCache: SmsTextCache,
    date: String,
    startsSection: Boolean,
    endsSection: Boolean,
    sectionGap: Boolean,
    state: SmsUiState,
    spam: Boolean,
    onAction: (SmsAction) -> Unit,
) {
    val row = conversation.latest
    val target = conversation.inboxTarget()
    val selecting = state.inboxSelection.isNotEmpty()
    val checked = row.threadId in state.inboxSelection
    val muted = row.threadId in state.inboxPreferences?.muted.orEmpty()
    var menuOpen by remember { mutableStateOf(false) }
    val toggle = { onAction(SmsAction.SelectInboxThread(target)) }
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val preview = smsText(row.body, textCache, preview = true)
    val top = if (startsSection) Space.gutter else 0.dp
    val bottom = if (endsSection) Space.gutter else 0.dp
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    Surface(
        modifier = Modifier.fillMaxWidth()
            .padding(top = if (sectionGap) Space.medium else 0.dp)
            .clip(shape)
            .then(if (selecting) Modifier.semantics { selected = checked } else Modifier)
            .combinedClickable(
                onLongClickLabel = stringResource(if (selecting) R.string.sms_inbox_select else R.string.sms_inbox_row_actions),
                onLongClick = {
                    if (selecting) toggle() else {
                        if (!spam) onAction(SmsAction.LoadInboxBlockStatus(target))
                        menuOpen = true
                    }
                },
                onClick = {
                    if (selecting) toggle()
                    else onAction(SmsAction.OpenThread(row, fromSearch = conversation.searchQuery.isNotBlank(), spam = spam))
                },
            ),
        color = when {
            checked -> colors.secondaryContainer
            conversation.pinned -> colors.surfaceContainer
            else -> colors.surfaceContainerLow
        },
        shape = shape,
    ) {
        Column {
            Row(
                Modifier.padding(horizontal = Space.compact, vertical = Space.medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
            ) {
                if (checked) {
                    Box(
                        Modifier.size(44.dp).background(colors.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = colors.onPrimary)
                    }
                } else SmsAvatar(contact)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        if (muted) {
                            Icon(
                                painterResource(R.drawable.ic_mute), stringResource(R.string.sms_inbox_muted),
                                Modifier.align(Alignment.CenterVertically).size(16.dp), tint = colors.onSurfaceVariant,
                            )
                        }
                        SmsIdentity(contact, row.address, Modifier.weight(1f).alignByBaseline())
                        Text(
                            date,
                            modifier = Modifier.weight(0.55f).alignByBaseline(),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            textAlign = if (rtl) TextAlign.Left else TextAlign.Right,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            preview,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            textAlign = if (rtl) TextAlign.Right else TextAlign.Left,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (conversation.unread > 0 || conversation.pinned) {
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(Space.tiny),
                            ) {
                                if (conversation.pinned) {
                                    Icon(
                                        painterResource(R.drawable.ic_pin),
                                        stringResource(R.string.sms_inbox_pinned),
                                        modifier = Modifier.size(16.dp),
                                        tint = colors.onSurfaceVariant,
                                    )
                                }
                                if (conversation.unread > 0) {
                                    val number = localizedNumber(conversation.unread)
                                    val label = pluralStringResource(R.plurals.sms_unread, conversation.unread, number)
                                    Surface(
                                        color = colors.tertiaryContainer,
                                        contentColor = colors.onTertiaryContainer,
                                        shape = CircleShape,
                                    ) {
                                        Text(
                                            number,
                                            modifier = Modifier.clearAndSetSemantics { contentDescription = label }
                                                .padding(horizontal = Space.small, vertical = 2.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!endsSection) HorizontalDivider(Modifier.padding(start = 68.dp, end = Space.compact))
        }
        InboxConversationMenu(conversation, state, spam, menuOpen && !selecting, { menuOpen = false }, onAction)
    }
}

@Composable
private fun SmsAccessPanel(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val access = state.access
    val description = when {
        !access.roleReady -> R.string.sms_role_pending
        !access.available -> R.string.sms_role_unavailable
        !access.held -> R.string.sms_role_description
        else -> R.string.sms_role_active
    }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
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
private fun MessageList(
    state: SmsUiState,
    thread: SmsRoute.Thread,
    messages: LazyPagingItems<SmsMessageRow>,
    listState: LazyListState,
    contacts: SmsContacts?,
    textCache: SmsTextCache,
    defaultTextScale: Float,
    onAction: (SmsAction) -> Unit,
) {
    val contact = contactFor(thread.address, contacts, state.access.contacts, state.threadContactRevision)
    val target = thread.searchMatch?.takeIf { state.threadQuery.isBlank() }
    var positioned by rememberSaveable(thread.id, target?.id) { mutableStateOf(false) }
    LaunchedEffect(target, messages, listState) {
        if (target != null && !positioned) {
            val index = snapshotFlow {
                val page = messages.itemSnapshotList.items
                if (messages.loadState.refresh !is LoadState.NotLoading || page.firstOrNull()?.threadId != thread.id) {
                    null
                } else {
                    val match = page.indexOfFirst { it.id == target.id }.coerceAtLeast(0)
                    match + if (messages.loadState.prepend is LoadState.Error) 1 else 0
                }
            }.filterNotNull().first()
            listState.scrollToItem(index)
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
    val staleMessages = messages.itemCount > 0 && messages.peek(0)?.threadId != thread.id
    ScreenLoading(state.access.read && (staleMessages || messages.isLoading() || state.threadActionRunning))
    val appearance = state.threadPreferences.appearance
    val scheme = MaterialTheme.colorScheme
    val conversationSurface = when (appearance) {
        ThreadAppearance.Default -> Modifier
        ThreadAppearance.Calm -> Modifier.clip(MaterialTheme.shapes.large).background(scheme.surfaceContainerLow)
        ThreadAppearance.Contrast -> Modifier.clip(MaterialTheme.shapes.large).background(scheme.surfaceContainer)
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (state.threadSelectionMode) {
            ThreadSelectionBar(state, thread, onAction)
        } else {
            ThreadHeader(
                thread, contact, state, searching, defaultTextScale,
                { if (searching) closeSearch() else showSearch = true }, onAction,
            )
        }
        if (state.access.read && searching && !state.threadSelectionMode) {
            val focus = remember { FocusRequester() }
            MessageSearchField(
                state.threadQuery,
                onAction,
                filled = true,
                modifier = Modifier.focusRequester(focus),
                onClose = closeSearch,
            )
            LaunchedEffect(showSearch) { if (showSearch) focus.requestFocus() }
        }
        Box(Modifier.weight(1f).fillMaxWidth().then(conversationSurface)) {
            when {
                !state.access.read -> SmsAccessPanel(state, onAction)
                staleMessages -> Unit
                messages.itemCount == 0 && messages.loadState.refresh is LoadState.Loading -> Unit
                messages.itemCount == 0 && messages.loadState.refresh is LoadState.Error -> ErrorRow(messages::retry)
                messages.itemCount == 0 -> Text(
                    stringResource(
                        when {
                            state.threadQuery.isNotBlank() -> R.string.sms_no_matches
                            thread.spam -> R.string.spam_empty_title
                            else -> R.string.sms_thread_empty
                        },
                    ),
                    modifier = Modifier.padding(Space.medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    val clipboard = rememberMessageClipboard()
                    val clockFormatter = rememberMessageClock()
                    if ((target == null || positioned) && !state.threadSelectionMode) {
                        ObserveVisibleMessages(thread.id, state.threadQuery, messages, listState, onAction)
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        reverseLayout = true,
                        verticalArrangement = Arrangement.spacedBy(Space.compact),
                        contentPadding = PaddingValues(
                            horizontal = if (appearance == ThreadAppearance.Default) 0.dp else Space.small,
                            vertical = Space.small,
                        ),
                    ) {
                        pagingBoundary(messages, newer = true)
                        items(
                            messages.itemCount,
                            key = messages.itemKey(SmsMessageRow::id),
                            contentType = messages.itemContentType { it.delivery == SmsDelivery.Received },
                        ) { index ->
                            val message = messages[index] ?: return@items
                            MessageBubble(
                                message, thread.spam, onAction, clipboard, clockFormatter, textCache,
                                textScale = state.threadPreferences.textScale ?: defaultTextScale,
                                appearance = appearance,
                                selectedForAction = if (state.threadSelectionMode) message.id in state.selectedMessageIds else null,
                                spamActionEnabled = !state.threadActionRunning,
                            )
                        }
                        pagingBoundary(messages, newer = false)
                    }
                    if (target == null || positioned) {
                        ConversationScrollDate(listState, messages, Modifier.align(Alignment.TopCenter))
                    }
                }
            }
        }
        if (!thread.spam && state.access.canSend && state.threadReplyAllowed == true && !state.threadSelectionMode) {
            ComposeControls(state, onAction, editRecipient = false)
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
    val topMessageId by remember(listState) {
        derivedStateOf {
            if (!listState.isScrollInProgress) null else listState.layoutInfo.visibleItemsInfo
                .filter { it.key is Long }
                .maxByOrNull { it.index }?.key as? Long
        }
    }
    val id = topMessageId ?: return
    val timestamp = messages.itemSnapshotList.items.firstOrNull { it.id == id }?.date ?: return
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
private fun Composer(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SmsIconButton(R.drawable.ic_back, R.string.sms_back, { onAction(SmsAction.Back) })
            Text(
                stringResource(R.string.sms_new_conversation),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        HorizontalDivider()
        Spacer(Modifier.weight(1f))
        if (state.access.canSend) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ComposeControls(state, onAction, editRecipient = true)
            }
        } else {
            SmsAccessPanel(state, onAction)
        }
    }
}

@Composable
private fun ComposeControls(state: SmsUiState, onAction: (SmsAction) -> Unit, editRecipient: Boolean) {
    val draft = state.draft
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (editRecipient) {
            val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    val picked = result.data?.data
                    if (picked != null) onAction(SmsAction.PickRecipient(picked)) else onAction(SmsAction.RecipientPickFailed)
                }
            }
            UnicodeTextField(
                value = draft.address,
                onValueChange = { onAction(SmsAction.EditAddress(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.sms_recipient),
                kind = InputKind.Phone,
                enabled = !state.sending,
                filled = true,
                trailingIcon = {
                    SmsIconButton(R.drawable.ic_person, R.string.sms_pick_contact, {
                        try {
                            pickContact.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI))
                        } catch (_: ActivityNotFoundException) {
                            onAction(SmsAction.RecipientPickFailed)
                        }
                    }, enabled = !state.sending)
                },
            )
        }
        // Re-enable this image picker and its MMS attachment button only when the user asks.
        // val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        //     if (uri != null) onAction(SmsAction.PickMmsImage(uri))
        // }
        if (draft.image != null) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Icon(painterResource(R.drawable.ic_attach_image), contentDescription = null)
                Text(stringResource(R.string.mms_image_attached), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                SmsIconButton(R.drawable.ic_close, R.string.mms_remove_image, { onAction(SmsAction.RemoveMmsImage) }, !state.sending)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Re-enable only when the user asks to show the MMS attachment button again.
            // SmsIconButton(
            //     R.drawable.ic_attach_image, R.string.mms_attach_image,
            //     {
            //         try {
            //             pickImage.launch("image/*")
            //         } catch (_: ActivityNotFoundException) {
            //             onAction(SmsAction.ThreadSettingsUnavailable)
            //         }
            //     },
            //     enabled = !state.sending && !state.preparingMms,
            // )
            UnicodeTextField(
                value = draft.body,
                onValueChange = { onAction(SmsAction.EditBody(it)) },
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.sms_body_label),
                maxLines = 4,
                enabled = !state.sending,
                filled = true,
                trailingIcon = { insertText -> MessageEmojiPicker(!state.sending, insertText) },
            )
            FilledIconButton(
                onClick = {
                    if (state.access.sims) onAction(SmsAction.Send) else onAction(SmsAction.RequestPermission(SmsPermission.Sim))
                },
                enabled = !state.sending && !state.preparingMms &&
                    (draft.body.isNotBlank() || draft.image != null) && draft.address.isNotBlank(),
                modifier = Modifier.size(56.dp),
                shape = MaterialTheme.shapes.medium,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.primary),
            ) {
                Icon(painterResource(R.drawable.ic_send), stringResource(R.string.sms_send))
            }
        }
        if (!state.access.sims) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }) {
                    Text(stringResource(R.string.sms_sim_access_request))
                }
            }
        }
    }
    if (state.sendSimOptions.isNotEmpty()) SendSimDialog(state.sendSimOptions, onAction)
}

@Composable
private fun SendSimDialog(sims: List<SmsSim>, onAction: (SmsAction) -> Unit) {
    val dismiss = { onAction(SmsAction.CancelSendSim) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.sms_choose_send_sim)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                sims.forEach { sim ->
                    val slot = stringResource(R.string.sms_sim_slot, localizedNumber(sim.slot + 1))
                    Surface(
                        onClick = { onAction(SmsAction.SendUsingSim(sim.id)) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(Modifier.padding(Space.compact)) {
                            Text(slot, style = MaterialTheme.typography.titleMedium)
                            if (sim.name.isNotBlank() && sim.name != slot) {
                                Text(sim.name, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = dismiss) { Text(stringResource(R.string.sms_cancel_send)) }
        },
    )
}

@Composable
private fun MessageSearchField(
    query: String,
    onAction: (SmsAction) -> Unit,
    filled: Boolean = false,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
) {
    UnicodeTextField(
        value = query,
        onValueChange = { onAction(SmsAction.Search(it)) },
        label = stringResource(R.string.sms_search),
        modifier = modifier.fillMaxWidth(),
        kind = InputKind.Search,
        filled = filled,
        trailingIcon = if (onClose == null) null else {
            { SmsIconButton(R.drawable.ic_close, R.string.sms_close_search, onClose) }
        },
    )
}

@Composable
private fun MessageBubble(
    message: SmsMessageRow,
    spam: Boolean,
    onAction: (SmsAction) -> Unit,
    clipboard: ClipboardManager?,
    clockFormatter: LocalizedDateFormat,
    textCache: SmsTextCache,
    textScale: Float = 1f,
    appearance: ThreadAppearance = ThreadAppearance.Default,
    selectedForAction: Boolean? = null,
    spamActionEnabled: Boolean = true,
) {
    val actions = stringResource(R.string.sms_message_actions)
    val clipLabel = stringResource(R.string.sms_clip_label)
    var menu by remember(message.id) { mutableStateOf(false) }
    var confirmRetry by rememberSaveable(message.id) { mutableStateOf(false) }
    val incoming = message.delivery == SmsDelivery.Received
    val leading = incoming
    val colors = MaterialTheme.colorScheme
    val bubbleColor = when {
        leading -> colors.surfaceContainerHigh
        appearance == ThreadAppearance.Calm -> colors.tertiaryContainer
        appearance == ThreadAppearance.Contrast -> colors.primary
        else -> colors.primaryContainer
    }
    val bubbleContent = when {
        leading -> colors.onSurface
        appearance == ThreadAppearance.Calm -> colors.onTertiaryContainer
        appearance == ThreadAppearance.Contrast -> colors.onPrimary
        else -> colors.onPrimaryContainer
    }
    val linkColor = if (leading) colors.primary else bubbleContent
    val body = smsText(message.body, textCache, linkColor = if (selectedForAction == null) linkColor else Color.Unspecified)
    val selection = if (selectedForAction == null) Modifier else Modifier.selectable(selectedForAction) {
        onAction(SmsAction.SelectThreadMessage(message.threadId, message.id))
    }
    Row(
        Modifier.fillMaxWidth().then(selection),
        horizontalArrangement = Arrangement.spacedBy(Space.tiny, if (leading) Alignment.Start else Alignment.End),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (selectedForAction != null) Checkbox(
            checked = selectedForAction,
            onCheckedChange = null,
            modifier = Modifier.align(Alignment.CenterVertically).padding(horizontal = Space.small),
        )
        if (!leading) MessageStamp(message, clockFormatter, Modifier.weight(0.24f, fill = false))
        Surface(
            modifier = Modifier.weight(0.74f, fill = false),
            color = bubbleColor,
            contentColor = bubbleContent,
            shape = messageBubbleShape(leading),
        ) {
            Box {
                Column(
                    (if (selectedForAction == null) Modifier.combinedClickable(
                        onLongClickLabel = actions,
                        onLongClick = { menu = true },
                        onClick = { menu = true },
                    ) else Modifier).padding(horizontal = Space.medium, vertical = Space.compact),
                    verticalArrangement = Arrangement.spacedBy(Space.tiny),
                ) {
                    SmsBubbleText(body, textScale)
                }
                DropdownMenu(expanded = menu && selectedForAction == null, onDismissRequest = { menu = false }) {
                    if (!spam && message.delivery in setOf(SmsDelivery.Failed, SmsDelivery.DeliveryFailed)) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sms_resend)) },
                            onClick = {
                                menu = false
                                confirmRetry = true
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sms_copy_message)) },
                        onClick = { menu = false; clipboard?.copySensitive(clipLabel, message.body) },
                    )
                    if (menu && incoming) {
                        val authCode by produceState<String?>(null, message.body) {
                            value = withContext(Dispatchers.Default) { AuthenticationDetector.codeForCopy(message.body) }
                        }
                        authCode?.let { code ->
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.sms_copy_otp)) },
                                onClick = { menu = false; clipboard?.copySensitive(clipLabel, code) },
                            )
                        }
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
        if (leading) MessageStamp(message, clockFormatter, Modifier.weight(0.24f, fill = false))
    }
    if (confirmRetry && selectedForAction == null) {
        AlertDialog(
            onDismissRequest = { confirmRetry = false },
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

private fun messageBubbleShape(leading: Boolean) = RoundedCornerShape(
    topStart = 20.dp,
    topEnd = 20.dp,
    bottomStart = if (leading) 6.dp else 20.dp,
    bottomEnd = if (leading) 20.dp else 6.dp,
)

@Composable
private fun SmsBubbleText(body: AnnotatedString, textScale: Float, modifier: Modifier = Modifier) {
    val style = MaterialTheme.typography.bodyLarge
    Text(
        body,
        modifier = modifier,
        style = style.copy(fontSize = style.fontSize * textScale, lineHeight = style.lineHeight * textScale),
        textAlign = TextAlign.Start,
    )
}

@Composable
private fun MessageStamp(message: SmsMessageRow, formatter: LocalizedDateFormat, modifier: Modifier = Modifier) {
    val time = remember(message.date, formatter) { formatter.format(Date(message.date)) }
    Column(modifier.padding(horizontal = 2.dp, vertical = Space.tiny)) {
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        val style = MaterialTheme.typography.labelSmall
        Text(time, style = style, color = color)
        deliveryLabel(message.delivery)?.let { label ->
            Text(stringResource(label), style = style, color = color)
        }
    }
}

@Composable
private fun MediaList(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    ScreenLoading(state.media.any { it.state == "downloading" }, label = R.string.mms_downloading)
    ScreenLoading(state.media.any { it.state == "sending" }, label = R.string.mms_sending)
    state.mmsPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = { onAction(SmsAction.CloseMmsPreview) },
            title = { Text(stringResource(R.string.mms_preview)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    if (preview.text.isNotEmpty()) Text(preview.text)
                    preview.image?.let { photo ->
                        Image(
                            bitmap = photo.asImageBitmap(),
                            contentDescription = stringResource(R.string.mms_image_attached),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onAction(SmsAction.CloseMmsPreview) }) { Text(stringResource(R.string.sms_close_emoji)) }
            },
        )
    }
    var exportKey by rememberSaveable { mutableStateOf<String?>(null) }
    var retryKey by rememberSaveable { mutableStateOf<String?>(null) }
    retryKey?.let { key ->
        AlertDialog(
            onDismissRequest = { retryKey = null },
            title = { Text(stringResource(R.string.sms_resend)) },
            text = { Text(stringResource(R.string.sms_resend_description)) },
            confirmButton = {
                TextButton(onClick = {
                    retryKey = null
                    onAction(SmsAction.RetryMms(key))
                }) { Text(stringResource(R.string.sms_resend)) }
            },
            dismissButton = {
                TextButton(onClick = { retryKey = null }) { Text(stringResource(R.string.sms_cancel_send)) }
            },
        )
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.wap.mms-message")) { uri ->
        val key = exportKey
        exportKey = null
        if (uri != null && key != null) onAction(SmsAction.ExportMms(key, uri))
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        item { TextButton(onClick = { onAction(SmsAction.Back) }) { Text(stringResource(R.string.sms_back)) } }
        item { PageHeading(stringResource(R.string.mms_title), stringResource(R.string.mms_description)) }
        if (state.media.isEmpty()) {
            item { Text(stringResource(R.string.mms_empty), style = MaterialTheme.typography.bodyMedium) }
        }
        items(state.media, key = MmsRecord::key) { record ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(Space.medium)) {
                    val label = when (record.state) {
                        "ready" -> R.string.mms_ready
                        "downloading" -> R.string.mms_downloading
                        "failed" -> R.string.mms_download_error
                        "sending" -> R.string.mms_sending
                        "sent" -> R.string.mms_sent
                        "send_failed" -> R.string.mms_send_error
                        else -> R.string.mms_pending
                    }
                    Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
                    Text(smsTime(record.receivedAt), style = MaterialTheme.typography.bodySmall)
                    if (record.outgoing || record.state == "ready") {
                        TextButton(onClick = { onAction(SmsAction.PreviewMms(record.key)) }) {
                            Text(stringResource(R.string.mms_preview))
                        }
                    }
                    if (state.access.held && !record.outgoing && record.state != "ready") {
                        TextButton(onClick = { onAction(SmsAction.DownloadMms(record.key)) }) {
                            Text(stringResource(if (record.state == "downloading") R.string.mms_retry else R.string.mms_download))
                        }
                    }
                    if (state.access.canSend && record.outgoing && record.state == "send_failed") {
                        TextButton(onClick = { retryKey = record.key }) {
                            Text(stringResource(R.string.sms_resend))
                        }
                    }
                    val hasMessage = record.outgoing || record.state == "ready"
                    TextButton(onClick = {
                        exportKey = record.key
                        save.launch(if (hasMessage) "message.mms" else "notice.mms")
                    }) {
                        Text(stringResource(if (hasMessage) R.string.mms_export else R.string.mms_export_notice))
                    }
                }
            }
        }
    }
}

@Composable
internal fun SmsSettings(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val access = state.access
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Text(
            stringResource(R.string.sms_access_title),
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        SmsAccessPanel(state, onAction)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column {
                PermissionSetting(
                    R.string.tab_contacts, R.string.sms_contacts_access_description,
                    R.string.sms_contacts_permission, access.contacts,
                ) { onAction(SmsAction.RequestPermission(SmsPermission.Contacts)) }
                if (access.available) {
                    HorizontalDivider()
                    PermissionSetting(
                        R.string.sms_sim_access_title, R.string.sms_sim_access_description,
                        R.string.sms_sim_access_request, access.sims,
                    ) { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }
                }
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
private fun contactFor(address: String, contacts: SmsContacts?, allowed: Boolean, revision: Long = 0): SmsContact? {
    val contact by produceState<SmsContact?>(null, address, contacts, allowed, revision) {
        value = null
        if (allowed) value = contacts?.find(address)
    }
    return contact
}

@Composable
internal fun localizedNumber(number: Int): String {
    val locale = LocalAppLocale.current
    return remember(number, locale) { NumberFormat.getIntegerInstance(locale).format(number) }
}

@Composable
private fun rememberSmsDateFormatter(skeleton: String): LocalizedDateFormat {
    val locale = LocalAppDateLocale.current
    return remember(skeleton, locale) { LocalizedDateFormat.getInstanceForSkeleton(skeleton, locale) }
}

@Composable
private fun rememberMessageClock(): LocalizedDateFormat {
    val context = LocalContext.current
    val clock = if (android.text.format.DateFormat.is24HourFormat(context)) "Hm" else "hm"
    return rememberSmsDateFormatter(clock)
}

@Composable
private fun rememberMessageClipboard(): ClipboardManager? {
    val context = LocalContext.current
    return remember(context) { context.getSystemService(ClipboardManager::class.java) }
}

@Composable
private fun smsTime(timestamp: Long): String {
    val locale = LocalAppDateLocale.current
    return remember(timestamp, locale) {
        LocalizedDateFormat.getDateTimeInstance(LocalizedDateFormat.SHORT, LocalizedDateFormat.SHORT, locale)
            .format(Date(timestamp))
    }
}

internal fun LazyPagingItems<*>.isLoading(): Boolean {
    val loads = loadState
    return loads.refresh is LoadState.Loading || loads.prepend is LoadState.Loading || loads.append is LoadState.Loading
}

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
internal fun ResetListOnChange(list: LazyListState, value: String) {
    var previous by rememberSaveable { mutableStateOf(value) }
    LaunchedEffect(list, value) {
        if (previous != value) {
            previous = value
            list.scrollToItem(0)
        }
    }
}

private data class VisibleMessages(
    val newest: SmsKey?,
    val refreshing: Boolean,
    val atStart: Boolean,
    val rows: List<VisibleSms>,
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
            var lastVisible = emptySet<Long>()
            var previousNewest: SmsKey? = null
            var followedNewest = false
            snapshotFlow {
                val page = messages.itemSnapshotList.items
                val atNewest = messages.loadState.prepend.endOfPaginationReached
                val prependRow = if (messages.loadState.prepend is LoadState.Error) 1 else 0
                val retryRow = if (messages.loadState.refresh is LoadState.Error && page.isNotEmpty()) 1 else 0
                val layout = list.layoutInfo
                val rows = layout.visibleItemsInfo.mapNotNull { item ->
                    val index = item.index - prependRow - retryRow
                    page.getOrNull(index)?.takeIf { it.id == item.key && it.delivery == SmsDelivery.Received }
                        ?.let { VisibleSms(it.id, !it.read) }
                }
                VisibleMessages(
                    newest = page.firstOrNull()?.smsKey?.takeIf { atNewest },
                    refreshing = messages.loadState.refresh is LoadState.Loading,
                    atStart = list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0,
                    rows = rows,
                )
            }.collect { (newest, refreshing, atStart, rows) ->
                val fresh = rows.filter { it.id !in lastVisible }
                lastVisible = rows.mapTo(HashSet(), VisibleSms::id)
                if (fresh.isNotEmpty()) dispatch(SmsAction.MessagesVisible(threadId, fresh))
                if (!refreshing) {
                    val before = previousNewest
                    if (query.isBlank() && followedNewest && newest != null && before != null &&
                        (newest.date > before.date || newest.date == before.date && newest.id > before.id)
                    ) {
                        list.scrollToItem(0)
                        followedNewest = true
                    } else {
                        followedNewest = newest != null && atStart
                    }
                    previousNewest = newest
                }
            }
        }
    }
}

@Composable
private fun ErrorRow(onRetry: () -> Unit) {
    Column {
        Text(stringResource(R.string.sms_read_error))
        TextButton(onClick = onRetry) { Text(stringResource(R.string.sms_retry)) }
    }
}

private fun deliveryLabel(delivery: SmsDelivery): Int? = when (delivery) {
    SmsDelivery.Received, SmsDelivery.Sent, SmsDelivery.Delivered -> null
    SmsDelivery.Draft -> R.string.sms_draft
    SmsDelivery.Sending -> R.string.sms_sending
    SmsDelivery.DeliveryPending -> R.string.sms_delivery_pending
    SmsDelivery.Failed -> R.string.sms_failed
    SmsDelivery.DeliveryFailed -> R.string.sms_delivery_failed
}
