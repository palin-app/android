package org.persiansms.app.feature.sms

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.icu.text.DateFormat as LocalizedDateFormat
import android.icu.util.Calendar
import android.os.Build
import android.os.PersistableBundle
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.persiansms.app.R
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.MessageEmptyState
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.Space
import org.persiansms.app.design.UnicodeTextField
import org.persiansms.app.design.vazirmatn
import org.persiansms.app.sms.AuthenticationDetector
import org.persiansms.app.sms.SmsContact
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.smsDestination
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
internal fun SmsInboxScreen(
    state: SmsUiState,
    contacts: SmsContacts?,
    menu: List<SmsMenuItem>,
    initialTextScale: Float,
    onTextScaleChange: (Float) -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val inboxScroll = rememberLazyListState()
    val textScale = rememberSaveable { mutableFloatStateOf(initialTextScale) }
    BackHandler(state.route != SmsRoute.Inbox) { onAction(SmsAction.Back) }
    when (val route = state.route) {
        SmsRoute.Inbox -> Box(Modifier.fillMaxSize()) {
            ConversationList(state, contacts, menu, inboxScroll, onAction)
            if (state.access.canSend) {
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.sms_new)) },
                    icon = { Icon(painterResource(R.drawable.ic_add), contentDescription = null) },
                    onClick = { onAction(SmsAction.Write) },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(start = Space.medium, bottom = Space.small),
                    shape = MaterialTheme.shapes.medium,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        SmsRoute.Media -> MediaList(state, onAction)
        is SmsRoute.Thread -> MessageList(state, route, contacts, textScale, onTextScaleChange, onAction)
        is SmsRoute.Composer -> Composer(state, onAction)
    }
}

@Composable
private fun ConversationList(
    state: SmsUiState,
    contacts: SmsContacts?,
    menu: List<SmsMenuItem>,
    listState: LazyListState,
    onAction: (SmsAction) -> Unit,
) {
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    val searching = searchOpen || state.query.isNotEmpty()
    val closeSearch = {
        searchOpen = false
        onAction(SmsAction.Search(""))
    }
    BackHandler(searching, onBack = closeSearch)

    LaunchedEffect(state.query, state.unreadOnly, state.inboxSim) {
        if (state.query.isNotBlank() || state.unreadOnly || state.inboxSim != null || searching) {
            listState.scrollToItem(0)
        }
    }
    LoadMoreOnScroll(listState, state, state.conversations.size + 1, onAction)
    val locale = LocalAppLocale.current
    val calendar = remember(locale) { Calendar.getInstance(locale) }
    val currentYear = calendar.apply { timeInMillis = System.currentTimeMillis() }.get(Calendar.YEAR)
    val shortDate = rememberSmsDateFormatter("MMMd")
    val fullDate = rememberSmsDateFormatter("yMMMd")
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = if (state.access.canSend) 88.dp else Space.medium),
    ) {
        item(key = "inbox-heading", contentType = "heading") {
            Column(
                Modifier.fillMaxWidth().padding(bottom = Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                SmsMasthead(R.string.inbox_title) {
                    if (state.access.read) {
                        SmsIconButton(
                            if (searching) R.drawable.ic_close else R.drawable.ic_search,
                            if (searching) R.string.sms_close_search else R.string.sms_search,
                            { if (searching) closeSearch() else searchOpen = true },
                        )
                    }
                    SmsMenu(menu + SmsMenuItem(R.string.mms_title) { onAction(SmsAction.Media) })
                }
                if (!state.access.canSend || state.access.missingSmsPermissions().isNotEmpty()) {
                    SmsAccessPanel(state, onAction)
                }
                if (state.access.read) {
                    if (searching) MessageSearchField(state.query, onAction, filled = true)
                    InboxFilters(state, onAction)
                }
            }
        }
        when {
            state.loading -> item(key = "inbox-loading", contentType = "loading") { LoadingRow() }
            state.failed -> item(key = "inbox-error", contentType = "error") { ErrorRow(onAction) }
            state.access.read && state.conversations.isEmpty() -> item(key = "inbox-empty", contentType = "empty") {
                when {
                    state.query.isNotBlank() -> MessageEmptyState(
                        icon = R.drawable.ic_search,
                        title = stringResource(R.string.sms_no_matches),
                        description = stringResource(R.string.sms_search_hint),
                    )
                    state.unreadOnly -> Text(
                        stringResource(R.string.sms_unread_empty),
                        Modifier.padding(Space.medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> MessageEmptyState(
                        icon = R.drawable.ic_inbox,
                        title = stringResource(R.string.inbox_empty_title),
                        description = stringResource(R.string.inbox_empty_body),
                    )
                }
            }
            state.access.read -> {
                itemsIndexed(
                    state.conversations,
                    key = { _, conversation -> conversation.latest.threadId },
                    contentType = { _, _ -> "conversation" },
                ) { index, conversation ->
                    val timestamp = conversation.latest.date
                    val date = remember(timestamp, currentYear, calendar, shortDate, fullDate) {
                        calendar.timeInMillis = timestamp
                        val formatter = if (calendar.get(Calendar.YEAR) == currentYear) shortDate else fullDate
                        formatter.format(Date(timestamp))
                    }
                    ConversationRow(
                        conversation = conversation,
                        contact = contactFor(conversation.latest.address, contacts, state.access.contacts),
                        date = date,
                        first = index == 0,
                        last = index == state.conversations.lastIndex,
                        onOpen = { onAction(SmsAction.OpenThread(conversation.latest)) },
                    )
                }
                loadMoreFooter(state, onAction)
            }
        }
    }
}

@Composable
private fun InboxFilters(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Space.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = !state.unreadOnly,
            onClick = { onAction(SmsAction.InboxFilter(false, state.inboxSim)) },
            label = { Text(stringResource(R.string.sms_filter_all)) },
        )
        FilterChip(
            selected = state.unreadOnly,
            onClick = { onAction(SmsAction.InboxFilter(true, state.inboxSim)) },
            label = { Text(stringResource(R.string.sms_filter_unread)) },
        )
        if (!state.access.sims) {
            SmsIconButton(R.drawable.ic_filter, R.string.sms_choose_sim, {
                onAction(SmsAction.RequestPermission(SmsPermission.Sim))
            })
        } else if (state.sims.size > 1) {
            state.sims.forEach { sim ->
                FilterChip(
                    selected = state.inboxSim == sim.id,
                    onClick = {
                        val selected = if (state.inboxSim == sim.id) null else sim.id
                        onAction(SmsAction.InboxFilter(state.unreadOnly, selected))
                    },
                    label = { Text(stringResource(R.string.sms_sim_slot, localizedNumber(sim.slot + 1))) },
                )
            }
        }
    }
}

private val previewWhitespace = Regex("""[\s\p{Z}\u0085]+""")
private val persianMessageRun = Regex("""\p{sc=Arabic}[\p{sc=Arabic}\p{M}\u200C\u200D]*""")
private val persianMessageStyle = SpanStyle(fontFamily = vazirmatn, fontWeight = FontWeight.Medium)

private fun AnnotatedString.Builder.appendMessageText(text: String) {
    val start = length
    append(text)
    persianMessageRun.findAll(text).forEach { match ->
        addStyle(persianMessageStyle, start + match.range.first, start + match.range.last + 1)
    }
}

@Composable
private fun ConversationRow(
    conversation: SmsConversation,
    contact: SmsContact?,
    date: String,
    first: Boolean,
    last: Boolean,
    onOpen: () -> Unit,
) {
    val row = conversation.latest
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val preview = remember(row.body) {
        buildAnnotatedString { appendMessageText(previewWhitespace.replace(row.body, " ").trim()) }
    }
    val top = if (first) 24.dp else 0.dp
    val bottom = if (last) 24.dp else 0.dp
    Surface(
        onClick = onOpen,
        modifier = Modifier.fillMaxWidth(),
        color = colors.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
    ) {
        Column {
            Row(
                Modifier.padding(horizontal = Space.compact, vertical = Space.medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
            ) {
                SmsAvatar(contact)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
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
                        if (conversation.unread > 0) {
                            val number = localizedNumber(conversation.unread)
                            val label = pluralStringResource(R.plurals.sms_unread, conversation.unread, number)
                            Box(Modifier.weight(0.38f), contentAlignment = Alignment.CenterEnd) {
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
            if (!last) HorizontalDivider(Modifier.padding(start = 68.dp, end = Space.compact))
        }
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
    contacts: SmsContacts?,
    textScale: MutableFloatState,
    onTextScaleChange: (Float) -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val contact = contactFor(thread.address, contacts, state.access.contacts)
    var showSearch by rememberSaveable(thread.id) { mutableStateOf(false) }
    val searching = showSearch || state.threadQuery.isNotEmpty()
    val closeSearch = {
        showSearch = false
        onAction(SmsAction.Search(""))
    }
    BackHandler(searching, onBack = closeSearch)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SmsIconButton(R.drawable.ic_back, R.string.sms_back, { onAction(SmsAction.Back) })
            SmsAvatar(contact)
            SmsIdentity(contact, thread.address, Modifier.weight(1f).semantics { heading() }, large = true)
            if (state.access.read) {
                SmsIconButton(
                    if (searching) R.drawable.ic_close else R.drawable.ic_search,
                    if (searching) R.string.sms_close_search else R.string.sms_search,
                    { if (searching) closeSearch() else showSearch = true },
                )
            }
        }
        HorizontalDivider()
        if (state.access.read && searching) MessageSearchField(state.threadQuery, onAction, filled = true)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !state.access.read -> SmsAccessPanel(state, onAction)
                state.loading -> LoadingRow()
                state.failed -> ErrorRow(onAction)
                state.messages.isEmpty() -> Text(
                    stringResource(if (state.threadQuery.isBlank()) R.string.sms_thread_empty else R.string.sms_no_matches),
                    modifier = Modifier.padding(Space.medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    val listState = rememberLazyListState()
                    val messages = state.messages
                    val calendar = remember { Calendar.getInstance() }
                    val clipboard = rememberMessageClipboard()
                    val dayFormatter = rememberSmsDateFormatter("yMMMMEEEEd")
                    val clockFormatter = rememberMessageClock()
                    LoadMoreOnScroll(listState, state, messages.size, onAction)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().messageTextZoom(textScale, onTextScaleChange),
                        state = listState,
                        reverseLayout = true,
                        verticalArrangement = Arrangement.spacedBy(Space.compact),
                        contentPadding = PaddingValues(vertical = Space.small),
                    ) {
                        itemsIndexed(
                            messages,
                            key = { _, message -> message.id },
                            contentType = { _, message -> message.delivery == SmsDelivery.Received },
                        ) { index, message ->
                            val older = messages.getOrNull(index + 1)?.date
                            val startsDay = remember(message.date, older, calendar) {
                                older == null || !sameDay(calendar, message.date, older)
                            }
                            Column {
                                if (startsDay) {
                                    val day = remember(dayFormatter, message.date) { dayFormatter.format(Date(message.date)) }
                                    Text(
                                        day,
                                        modifier = Modifier.fillMaxWidth().padding(vertical = Space.medium)
                                            .semantics { heading() },
                                        style = MaterialTheme.typography.labelMedium,
                                        textAlign = TextAlign.Center,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                MessageBubble(
                                    message, archived = false, onAction, clipboard, clockFormatter, textScale.floatValue,
                                )
                            }
                        }
                        loadMoreFooter(state, onAction)
                    }
                }
            }
        }
        val canReply = remember(thread.address) { smsDestination(thread.address) != null }
        if (state.access.canSend && canReply) {
            ComposeControls(state, onAction, editRecipient = false)
        }
    }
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
                    SmsIconButton(R.drawable.ic_add, R.string.sms_pick_contact, {
                        try {
                            pickContact.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI))
                        } catch (_: ActivityNotFoundException) {
                            onAction(SmsAction.RecipientPickFailed)
                        }
                    }, enabled = !state.sending)
                },
            )
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.Bottom,
        ) {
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
                enabled = !state.sending && draft.body.isNotBlank() && draft.address.isNotBlank(),
                modifier = Modifier.size(56.dp),
                shape = MaterialTheme.shapes.medium,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.primary),
            ) {
                if (state.sending) {
                    val label = stringResource(R.string.sms_sending)
                    CircularProgressIndicator(
                        Modifier.size(22.dp).clearAndSetSemantics { contentDescription = label },
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(painterResource(R.drawable.ic_send), stringResource(R.string.sms_send))
                }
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
internal fun SmsArchiveScreen(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val listState = rememberLazyListState()
    val clipboard = rememberMessageClipboard()
    val clockFormatter = rememberMessageClock(includeDate = true)
    LoadMoreOnScroll(listState, state, state.archive.size + 2, onAction)
    LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        item(key = "archive-heading", contentType = "heading") {
            PageHeading(stringResource(R.string.archive_title), stringResource(R.string.archive_subtitle))
        }
        if (state.access.read) {
            item(key = "archive-search", contentType = "search") { MessageSearchField(state.archiveQuery, onAction) }
        }
        when {
            !state.access.read -> item(key = "archive-access", contentType = "access") { SmsAccessPanel(state, onAction) }
            state.loading -> item(key = "archive-loading", contentType = "loading") { LoadingRow() }
            state.failed -> item(key = "archive-error", contentType = "error") { ErrorRow(onAction) }
            state.archive.isEmpty() -> item(key = "archive-empty", contentType = "empty") {
                MessageEmptyState(
                    icon = R.drawable.ic_archive,
                    title = stringResource(if (state.archiveQuery.isBlank()) R.string.archive_empty_title else R.string.sms_no_matches),
                    description = stringResource(if (state.archiveQuery.isBlank()) R.string.archive_empty_body else R.string.sms_search_hint),
                )
            }
            else -> {
                items(state.archive, key = SmsMessageRow::id, contentType = { "archive-message" }) {
                    MessageBubble(it, archived = true, onAction, clipboard, clockFormatter)
                }
                loadMoreFooter(state, onAction)
            }
        }
    }
}

@Composable
private fun MessageSearchField(query: String, onAction: (SmsAction) -> Unit, filled: Boolean = false) {
    UnicodeTextField(
        value = query,
        onValueChange = { onAction(SmsAction.Search(it)) },
        label = stringResource(R.string.sms_search),
        modifier = Modifier.fillMaxWidth(),
        kind = InputKind.Search,
        filled = filled,
    )
}

@Composable
private fun MessageBubble(
    message: SmsMessageRow,
    archived: Boolean,
    onAction: (SmsAction) -> Unit,
    clipboard: ClipboardManager?,
    clockFormatter: LocalizedDateFormat,
    textScale: Float = 1f,
) {
    val actions = stringResource(R.string.sms_message_actions)
    val clipLabel = stringResource(R.string.sms_clip_label)
    var menu by remember(message.id) { mutableStateOf(false) }
    val incoming = message.delivery == SmsDelivery.Received
    val leading = incoming || archived
    val colors = MaterialTheme.colorScheme
    val linkColor = if (leading) colors.primary else colors.onPrimaryContainer
    val plainBody = remember(message.body) {
        buildAnnotatedString {
            appendMessageText(message.body)
            var start = 0
            message.body.splitToSequence('\n').forEach { line ->
                val end = (start + line.length + 1).coerceAtMost(message.body.length)
                if (line.any(Char::isDigit) && line.none(Char::isLetter)) {
                    addStyle(ParagraphStyle(textDirection = TextDirection.Ltr), start, end)
                }
                start = end
            }
        }
    }
    val body = key(message.body, linkColor) {
        val linkedBody by produceState(plainBody) {
            value = withContext(Dispatchers.Default) {
                val text = SpannableString(message.body)
                if (!Linkify.addLinks(text, Linkify.WEB_URLS)) {
                    plainBody
                } else {
                    val styles = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                    buildAnnotatedString {
                        append(plainBody)
                        text.getSpans(0, text.length, URLSpan::class.java).forEach { span ->
                            addLink(LinkAnnotation.Url(span.url, styles), text.getSpanStart(span), text.getSpanEnd(span))
                        }
                    }
                }
            }
        }
        linkedBody
    }
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.tiny, if (leading) Alignment.Start else Alignment.End),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!leading) MessageStamp(message, clockFormatter, Modifier.weight(0.24f, fill = false))
        Surface(
            modifier = Modifier.weight(0.74f, fill = false),
            color = if (leading) colors.surfaceContainerHigh else colors.primaryContainer,
            contentColor = if (leading) colors.onSurface else colors.onPrimaryContainer,
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = if (leading) 6.dp else 20.dp,
                bottomEnd = if (leading) 20.dp else 6.dp,
            ),
        ) {
            Box {
                Column(
                    Modifier.combinedClickable(
                        onLongClickLabel = actions,
                        onLongClick = { menu = true },
                        onClick = { menu = true },
                    ).padding(horizontal = Space.medium, vertical = Space.compact),
                    verticalArrangement = Arrangement.spacedBy(Space.tiny),
                ) {
                    if (archived) SmsIdentity(null, message.address)
                    val style = MaterialTheme.typography.bodyLarge
                    Text(
                        body,
                        style = style.copy(fontSize = style.fontSize * textScale, lineHeight = style.lineHeight * textScale),
                        textAlign = TextAlign.Start,
                    )
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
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
                        text = { Text(stringResource(if (archived) R.string.sms_restore_message else R.string.sms_archive_message)) },
                        onClick = { menu = false; onAction(SmsAction.Archive(message.id, !archived)) },
                    )
                }
            }
        }
        if (leading) MessageStamp(message, clockFormatter, Modifier.weight(0.24f, fill = false))
    }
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

private fun ClipboardManager.copySensitive(label: String, value: String) {
    val clip = ClipData.newPlainText(label, value)
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    setPrimaryClip(clip)
}

@Composable
private fun MediaList(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    var exportKey by rememberSaveable { mutableStateOf<String?>(null) }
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
                        else -> R.string.mms_pending
                    }
                    Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
                    Text(smsTime(record.receivedAt), style = MaterialTheme.typography.bodySmall)
                    if (state.access.held && record.state != "ready") {
                        TextButton(onClick = { onAction(SmsAction.DownloadMms(record.key)) }) {
                            Text(stringResource(if (record.state == "downloading") R.string.mms_retry else R.string.mms_download))
                        }
                    }
                    TextButton(onClick = {
                        exportKey = record.key
                        save.launch(if (record.state == "ready") "message.mms" else "notice.mms")
                    }) {
                        Text(stringResource(if (record.state == "ready") R.string.mms_export else R.string.mms_export_notice))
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
                if (Build.VERSION.SDK_INT >= 33 && access.roleReady && access.held) {
                    HorizontalDivider()
                    PermissionSetting(
                        R.string.sms_notifications_access_title, R.string.sms_notifications_access_description,
                        R.string.sms_notifications_permission, access.notifications,
                    ) { onAction(SmsAction.RequestPermission(SmsPermission.Notifications)) }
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
private fun contactFor(address: String, contacts: SmsContacts?, allowed: Boolean): SmsContact? {
    val contact by produceState<SmsContact?>(null, address, contacts, allowed) {
        value = null
        if (allowed) value = contacts?.find(address)
    }
    return contact
}

@Composable
private fun localizedNumber(number: Int): String {
    val locale = LocalAppLocale.current
    return remember(number, locale) { NumberFormat.getIntegerInstance(locale).format(number) }
}

@Composable
private fun rememberSmsDateFormatter(skeleton: String): LocalizedDateFormat {
    val locale = LocalAppLocale.current
    return remember(skeleton, locale) { LocalizedDateFormat.getInstanceForSkeleton(skeleton, locale) }
}

@Composable
private fun rememberMessageClock(includeDate: Boolean = false): LocalizedDateFormat {
    val context = LocalContext.current
    val clock = if (android.text.format.DateFormat.is24HourFormat(context)) "Hm" else "hm"
    return rememberSmsDateFormatter(if (includeDate) "yMd$clock" else clock)
}

@Composable
private fun rememberMessageClipboard(): ClipboardManager? {
    val context = LocalContext.current
    return remember(context) { context.getSystemService(ClipboardManager::class.java) }
}

private fun sameDay(calendar: Calendar, first: Long, second: Long): Boolean {
    calendar.timeInMillis = first
    val year = calendar.get(Calendar.YEAR)
    val day = calendar.get(Calendar.DAY_OF_YEAR)
    calendar.timeInMillis = second
    return year == calendar.get(Calendar.YEAR) && day == calendar.get(Calendar.DAY_OF_YEAR)
}

@Composable
private fun smsTime(timestamp: Long): String {
    val locale = LocalAppLocale.current
    return remember(timestamp, locale) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale).format(Date(timestamp))
    }
}

@Composable
private fun LoadingRow() {
    Box(Modifier.fillMaxWidth().padding(Space.medium), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

private fun LazyListScope.loadMoreFooter(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    if (state.loadingMore) {
        item(key = "more-loading", contentType = "loading") { LoadingRow() }
    } else if (state.loadMoreFailed) {
        item(key = "more-retry", contentType = "retry") {
            TextButton(onClick = { onAction(SmsAction.More) }) { Text(stringResource(R.string.sms_retry)) }
        }
    }
}

@Composable
private fun LoadMoreOnScroll(
    listState: LazyListState,
    state: SmsUiState,
    itemCount: Int,
    onAction: (SmsAction) -> Unit,
) {
    val canLoadMore = state.canLoadMore && !state.loadMoreFailed
    val dispatch by rememberUpdatedState(onAction)
    LaunchedEffect(listState, itemCount, canLoadMore) {
        if (canLoadMore) {
            snapshotFlow {
                val layout = listState.layoutInfo
                layout.totalItemsCount == itemCount && layout.visibleItemsInfo.any { it.index >= itemCount - 6 }
            }.first { it }
            dispatch(SmsAction.More)
        }
    }
}

@Composable
private fun ErrorRow(onAction: (SmsAction) -> Unit) {
    Column {
        Text(stringResource(R.string.sms_read_error))
        TextButton(onClick = { onAction(SmsAction.Retry) }) { Text(stringResource(R.string.sms_retry)) }
    }
}

private fun deliveryLabel(delivery: SmsDelivery): Int? = when (delivery) {
    SmsDelivery.Received -> null
    SmsDelivery.Draft -> R.string.sms_draft
    SmsDelivery.Sending -> R.string.sms_sending
    SmsDelivery.Sent -> R.string.sms_sent
    SmsDelivery.Delivered -> R.string.sms_delivered
    SmsDelivery.Failed -> R.string.sms_failed
    SmsDelivery.DeliveryFailed -> R.string.sms_delivery_failed
}
