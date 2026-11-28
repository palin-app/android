package org.persiansms.app.feature.sms

import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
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
import org.persiansms.app.sms.AuthenticationDetector
import org.persiansms.app.sms.SmsContact
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsMessageRow
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date

@Composable
internal fun SmsInboxScreen(state: SmsUiState, contacts: SmsContacts?, onAction: (SmsAction) -> Unit) {
    BackHandler(state.route != SmsRoute.Inbox) {
        onAction(SmsAction.Back)
    }
    when (val route = state.route) {
        SmsRoute.Inbox -> ConversationList(state, contacts, onAction)
        SmsRoute.Media -> MediaList(state, onAction)
        is SmsRoute.Thread -> MessageList(state, route, contacts, onAction)
        is SmsRoute.Composer -> Composer(state, onAction)
    }
}

@Composable
private fun ConversationList(state: SmsUiState, contacts: SmsContacts?, onAction: (SmsAction) -> Unit) {
    val listState = rememberLazyListState()
    LoadMoreOnScroll(listState, state, state.conversations.size + 2, onAction)
    LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        item { PageHeading(stringResource(R.string.inbox_title), stringResource(R.string.inbox_subtitle)) }
        item {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                if (!state.access.canSend || state.access.missingSmsPermissions().isNotEmpty()) {
                    SmsAccessPanel(state, onAction)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    if (state.access.canSend) {
                        Button(onClick = { onAction(SmsAction.Write) }) { Text(stringResource(R.string.sms_new)) }
                    }
                    TextButton(onClick = { onAction(SmsAction.Media) }) { Text(stringResource(R.string.mms_title)) }
                }
                if (state.access.read) {
                    MessageSearchField(state.query, onAction)
                    if (!state.access.contacts) {
                        TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Contacts)) }) {
                            Text(stringResource(R.string.sms_contacts_permission))
                        }
                    }
                }
            }
        }
        when {
            state.loading -> item { LoadingRow() }
            state.failed -> item { ErrorRow(onAction) }
            state.access.read && state.conversations.isEmpty() -> item {
                MessageEmptyState(
                    icon = R.drawable.ic_inbox,
                    title = stringResource(if (state.query.isBlank()) R.string.inbox_empty_title else R.string.sms_no_matches),
                    description = stringResource(if (state.query.isBlank()) R.string.inbox_empty_body else R.string.sms_search_hint),
                )
            }
            state.access.read -> {
                items(state.conversations, key = { it.latest.threadId }) { conversation ->
                    val row = conversation.latest
                    val contact = contactFor(row.address, contacts, state.access.contacts)
                    Surface(
                        onClick = { onAction(SmsAction.OpenThread(row)) },
                        modifier = Modifier.fillMaxWidth(),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.large,
                    ) {
                        Row(
                            Modifier.padding(Space.medium),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(Space.compact),
                        ) {
                            Avatar(contact, row.address)
                            Column(Modifier.weight(1f)) {
                                Identity(contact, row.address)
                                Text(
                                    row.body,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(smsTime(row.date), style = MaterialTheme.typography.labelSmall)
                                if (conversation.unread > 0) {
                                    val locale = LocalAppLocale.current
                                    val number = remember(conversation.unread, locale) {
                                        NumberFormat.getIntegerInstance(locale).format(conversation.unread)
                                    }
                                    Text(
                                        pluralStringResource(R.plurals.sms_unread, conversation.unread, number),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
                if (state.loadingMore && state.more) item { LoadingRow() }
            }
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
    onAction: (SmsAction) -> Unit,
) {
    val contact = contactFor(thread.address, contacts, state.access.contacts)
    var showSearch by rememberSaveable(thread.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { onAction(SmsAction.Back) }) { Text(stringResource(R.string.sms_back)) }
            if (state.access.read && !showSearch) {
                TextButton(onClick = { showSearch = true }) { Text(stringResource(R.string.sms_search)) }
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            Avatar(contact, thread.address)
            Identity(contact, thread.address)
        }
        if (state.access.read && (showSearch || state.threadQuery.isNotEmpty())) {
            MessageSearchField(state.threadQuery, onAction)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                !state.access.read -> SmsAccessPanel(state, onAction)
                state.loading -> LoadingRow()
                state.failed -> ErrorRow(onAction)
                state.messages.isEmpty() -> Text(
                    stringResource(if (state.threadQuery.isBlank()) R.string.sms_thread_empty else R.string.sms_no_matches),
                )
                else -> {
                    val listState = rememberLazyListState()
                    LoadMoreOnScroll(listState, state, state.messages.size, onAction)
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        state = listState,
                        reverseLayout = true,
                        verticalArrangement = Arrangement.spacedBy(Space.small),
                        contentPadding = PaddingValues(vertical = Space.small),
                    ) {
                        items(state.messages, key = SmsMessageRow::id) { MessageBubble(it, false, onAction) }
                        if (state.loadingMore && state.more) item { LoadingRow() }
                    }
                }
            }
        }
        if (state.access.canSend && thread.address.isNotBlank()) {
            ComposeControls(state, onAction, editRecipient = false)
        }
    }
}

@Composable
private fun Composer(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        item { TextButton(onClick = { onAction(SmsAction.Back) }) { Text(stringResource(R.string.sms_back)) } }
        item { PageHeading(stringResource(R.string.sms_new)) }
        item {
            if (state.access.canSend) ComposeControls(state, onAction, editRecipient = true) else SmsAccessPanel(state, onAction)
        }
    }
}

@Composable
private fun ComposeControls(state: SmsUiState, onAction: (SmsAction) -> Unit, editRecipient: Boolean) {
    val draft = state.draft
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (editRecipient) {
            UnicodeTextField(
                value = draft.address,
                onValueChange = { onAction(SmsAction.EditAddress(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.sms_recipient),
                kind = InputKind.Phone,
                enabled = !state.sending,
            )
        }
        UnicodeTextField(
            value = draft.body,
            onValueChange = { onAction(SmsAction.EditBody(it)) },
            modifier = Modifier.fillMaxWidth(),
            label = stringResource(R.string.sms_body_label),
            minLines = if (editRecipient) 3 else 1,
            maxLines = if (editRecipient) 8 else 4,
            enabled = !state.sending,
        )
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (state.sims.isNotEmpty()) {
                SimPicker(state, onAction)
            } else if (!state.access.sims) {
                TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }) {
                    Text(stringResource(R.string.sms_choose_sim))
                }
            }
            Button(
                onClick = { onAction(SmsAction.Send) },
                enabled = !state.sending && draft.body.isNotBlank() && draft.address.isNotBlank(),
            ) {
                Text(stringResource(if (state.sending) R.string.sms_sending else R.string.sms_send))
            }
        }
    }
}

@Composable
private fun SimPicker(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val locale = LocalAppLocale.current
    Box {
        val current = state.sims.firstOrNull { it.id == state.draft.sim }
        TextButton(onClick = { expanded = true }, enabled = !state.sending) {
            val label = if (current == null) {
                stringResource(R.string.sms_default_sim)
            } else {
                current.name.ifBlank { stringResource(R.string.sms_sim_slot, NumberFormat.getIntegerInstance(locale).format(current.slot + 1)) }
            }
            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sms_default_sim)) },
                onClick = { expanded = false; onAction(SmsAction.ChooseSim(null)) },
            )
            state.sims.forEach { sim ->
                val label = sim.name.ifBlank {
                    stringResource(R.string.sms_sim_slot, NumberFormat.getIntegerInstance(locale).format(sim.slot + 1))
                }
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = { expanded = false; onAction(SmsAction.ChooseSim(sim.id)) },
                )
            }
        }
    }
}

@Composable
internal fun SmsArchiveScreen(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val listState = rememberLazyListState()
    LoadMoreOnScroll(listState, state, state.archive.size + 2, onAction)
    LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        item { PageHeading(stringResource(R.string.archive_title), stringResource(R.string.archive_subtitle)) }
        if (state.access.read) {
            item { MessageSearchField(state.archiveQuery, onAction) }
        }
        when {
            !state.access.read -> item { SmsAccessPanel(state, onAction) }
            state.loading -> item { LoadingRow() }
            state.failed -> item { ErrorRow(onAction) }
            state.archive.isEmpty() -> item {
                MessageEmptyState(
                    icon = R.drawable.ic_archive,
                    title = stringResource(if (state.archiveQuery.isBlank()) R.string.archive_empty_title else R.string.sms_no_matches),
                    description = stringResource(if (state.archiveQuery.isBlank()) R.string.archive_empty_body else R.string.sms_search_hint),
                )
            }
            else -> {
                items(state.archive, key = SmsMessageRow::id) { MessageBubble(it, true, onAction) }
                if (state.loadingMore && state.more) item { LoadingRow() }
            }
        }
    }
}

@Composable
private fun MessageSearchField(query: String, onAction: (SmsAction) -> Unit) {
    UnicodeTextField(
        value = query,
        onValueChange = { onAction(SmsAction.Search(it)) },
        label = stringResource(R.string.sms_search),
        modifier = Modifier.fillMaxWidth(),
        kind = InputKind.Search,
    )
}

@Composable
private fun MessageBubble(message: SmsMessageRow, archived: Boolean, onAction: (SmsAction) -> Unit) {
    val context = LocalContext.current
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    val actions = stringResource(R.string.sms_message_actions)
    val clipLabel = stringResource(R.string.sms_clip_label)
    var menu by remember(message.id) { mutableStateOf(false) }
    val incoming = message.delivery == SmsDelivery.Received
    val color = if (incoming || archived) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.primaryContainer
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (incoming || archived) Arrangement.Start else Arrangement.End,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 440.dp),
            color = color,
            shape = MaterialTheme.shapes.large,
        ) {
            Box {
                Column(
                    Modifier.combinedClickable(
                        onLongClickLabel = actions,
                        onLongClick = { menu = true },
                        onClick = { menu = true },
                    ).padding(Space.compact),
                    verticalArrangement = Arrangement.spacedBy(Space.tiny),
                ) {
                    if (archived) Identity(null, message.address)
                    Text(message.body, style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        Text(smsTime(message.date), style = MaterialTheme.typography.labelSmall)
                        deliveryLabel(message.delivery)?.let {
                            Text(stringResource(it), style = MaterialTheme.typography.labelSmall)
                        }
                    }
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
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Text(
            stringResource(R.string.sms_access_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        SmsAccessPanel(state, onAction)
        if (state.access.roleReady && state.access.held && !state.access.notifications && Build.VERSION.SDK_INT >= 33) {
            TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Notifications)) }) {
                Text(stringResource(R.string.sms_notifications_permission))
            }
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
private fun Avatar(contact: SmsContact?, address: String) {
    val photo = contact?.photo
    if (photo != null) {
        Image(photo.asImageBitmap(), null, Modifier.size(Space.extraLarge).clip(CircleShape), contentScale = ContentScale.Crop)
    } else {
        Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = CircleShape) {
            Box(Modifier.size(Space.extraLarge), contentAlignment = Alignment.Center) {
                Text(
                    contact?.name.orEmpty().ifBlank { address }.firstOrNull()?.uppercase().orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun Identity(contact: SmsContact?, address: String) {
    val name = contact?.name.orEmpty()
    val style = MaterialTheme.typography.titleMedium
    Text(
        name.ifBlank { address.ifBlank { stringResource(R.string.sms_unknown_sender) } },
        style = if (name.isBlank() && address.isNotBlank()) style.copy(textDirection = TextDirection.Ltr) else style,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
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

@Composable
private fun LoadMoreOnScroll(
    listState: LazyListState,
    state: SmsUiState,
    itemCount: Int,
    onAction: (SmsAction) -> Unit,
) {
    val canLoadMore = state.canLoadMore
    val dispatch by rememberUpdatedState(onAction)
    LaunchedEffect(listState, itemCount, canLoadMore) {
        if (canLoadMore) {
            snapshotFlow {
                val layout = listState.layoutInfo
                layout.totalItemsCount == itemCount && layout.visibleItemsInfo.any { it.index >= itemCount - 3 }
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
