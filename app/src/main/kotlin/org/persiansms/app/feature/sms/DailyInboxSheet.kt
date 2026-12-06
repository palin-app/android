package org.persiansms.app.feature.sms

import android.icu.util.TimeZone
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import kotlinx.coroutines.flow.StateFlow
import org.persiansms.app.R
import org.persiansms.app.design.EmptyState
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.LoadingListPlaceholder
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.SlidingSheet
import org.persiansms.app.design.Space
import org.persiansms.app.sms.DailyInboxCounts
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsMessageRow

internal val DailyInboxSection.title: Int
    get() = if (this == DailyInboxSection.Spam) R.string.sms_today_spam else R.string.sms_today_inbox

internal val DailyInboxSection.icon: Int
    get() = if (this == DailyInboxSection.Spam) R.drawable.ic_spam else R.drawable.ic_inbox

internal fun DailyInboxSection.count(counts: DailyInboxCounts?): Int? =
    if (this == DailyInboxSection.Spam) counts?.spam else counts?.messages

@Composable
internal fun DailyInboxSheet(
    section: DailyInboxSection,
    state: SmsUiState,
    requests: StateFlow<DailyInboxRequest?>?,
    pages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>?,
    contacts: SmsContacts?,
    onDismiss: () -> Unit,
    onOpenConversation: (SmsMessageRow, DailyInboxRequest) -> Unit,
) {
    val request = requests?.collectAsStateWithLifecycle()?.value?.takeIf {
        it.section == section && it.accessGeneration == state.readAccessGeneration && state.access.read
    }
    val messages = pages.collectSmsPages(request, state.readAccessGeneration)
    val page = messages.itemSnapshotList
    val listState = key(request) { rememberLazyListState() }
    val zone = remember(request?.day?.zone) { request?.day?.zone?.let(TimeZone::getTimeZone) }
    val timeLabel = rememberMessageTimeLabel(zone)
    val duplicates = remember(page.items) { duplicateRowIndices(page.items, SmsMessageRow::threadId) }
    val colors = MaterialTheme.colorScheme
    val spam = section == DailyInboxSection.Spam
    val refresh = messages.loadState.refresh
    SlidingSheet(onDismiss, maxWidth = 520.dp, showDragHandle = true) { enabled, dismissThen ->
        SheetHeader(section.title, onClose = { dismissThen {} }, enabled = enabled)
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
            contentPadding = PaddingValues(start = Space.medium, end = Space.medium, bottom = Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            if (request == null || page.isEmpty()) {
                item("status", "status") {
                    when {
                        request == null -> LoadingListPlaceholder(inSelectionPanel = true)
                        refresh is LoadState.Error -> ErrorRow(messages::retry)
                        refresh is LoadState.Loading -> LoadingListPlaceholder(inSelectionPanel = true)
                        else -> EmptyState(
                            section.icon,
                            stringResource(if (spam) R.string.sms_today_empty_spam else R.string.sms_today_empty_inbox),
                        )
                    }
                }
            } else {
                pagingBoundary(messages, newer = true)
                items(
                    page.size,
                    key = { index ->
                        if (index in duplicates) "daily-duplicate-$index"
                        else page[index]?.threadId ?: "daily-placeholder-$index"
                    },
                    contentType = { "conversation" },
                ) { index ->
                    val message = (if (messages.itemSnapshotList === page) messages[index] else page[index]) ?: return@items
                    if (index in duplicates) return@items
                    val contact = contactFor(message.address, contacts, state.access.contacts, state.contactRevision, 36.dp)
                    val shape = MaterialTheme.shapes.large
                    Surface(
                        modifier = Modifier.fillMaxWidth().clip(shape).clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClickLabel = stringResource(R.string.sms_spam_open_conversation),
                        ) { dismissThen { onOpenConversation(message, request) } },
                        shape = shape,
                        color = colors.surfaceContainer,
                    ) {
                        Column(
                            Modifier.padding(Space.medium),
                            verticalArrangement = Arrangement.spacedBy(Space.small),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(Space.small),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SmsAvatar(contact, size = 36.dp)
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                                    SmsIdentity(contact, message.address)
                                    Text(remember(message.date, timeLabel) { timeLabel(message.date) }, color = colors.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelMedium)
                                }
                                Icon(
                                    painterResource(R.drawable.ic_arrow_forward), contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = colors.onSurfaceVariant,
                                )
                            }
                            Text(
                                message.body,
                                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                pagingBoundary(messages, newer = false)
                if (messages.loadState.append is LoadState.Loading || messages.loadState.prepend is LoadState.Loading) {
                    item("page-loading", "status") { InlineLoadingProgress(loading = true) }
                }
            }
        }
    }
}
