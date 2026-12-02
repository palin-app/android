package org.persiansms.app.feature.sms

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import java.util.Date
import kotlinx.coroutines.flow.Flow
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
    pages: Flow<PagingData<SmsMessageRow>>,
    contacts: SmsContacts?,
    onDismiss: () -> Unit,
) {
    val messages = pages.collectAsLazyPagingItems()
    val clock = rememberMessageClock()
    val dateFormatter = rememberSmsDateFormatter("yMMMMEEEEd")
    val summary = state.dailyInbox
    val count = section.count(summary?.counts)
    val colors = MaterialTheme.colorScheme
    val spam = section == DailyInboxSection.Spam
    val refresh = messages.loadState.refresh
    var expandedId by rememberSaveable(section, summary?.dayStart) { mutableStateOf<Long?>(null) }
    SlidingSheet(onDismiss, maxWidth = 520.dp, showDragHandle = true) { enabled, dismissThen ->
        SheetHeader(section.title, onClose = { dismissThen {} }, enabled = enabled)
        LazyColumn(
            modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
            contentPadding = PaddingValues(start = Space.medium, end = Space.medium, bottom = Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            item("day", "day") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = colors.tertiaryContainer,
                    contentColor = colors.onTertiaryContainer,
                ) {
                    Row(
                        Modifier.padding(Space.medium),
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(section.icon), contentDescription = null)
                        Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                            Text(
                                if (count == null) stringResource(R.string.sms_today_count_unavailable)
                                else pluralStringResource(R.plurals.sms_today_message_count, count, localizedNumber(count)),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            summary?.dayStart?.let { day ->
                                Text(dateFormatter.format(Date(day)), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }
            if (messages.itemCount == 0) {
                item("status", "status") {
                    when (refresh) {
                        is LoadState.Loading -> LoadingListPlaceholder(inSelectionPanel = true)
                        is LoadState.Error -> ErrorRow(messages::retry)
                        is LoadState.NotLoading -> EmptyState(
                            section.icon,
                            stringResource(if (spam) R.string.sms_today_empty_spam else R.string.sms_today_empty_inbox),
                        )
                    }
                }
            } else {
                pagingBoundary(messages, newer = true)
                items(messages.itemCount, key = messages.itemKey(SmsMessageRow::id), contentType = { "message" }) { index ->
                    val message = messages[index] ?: return@items
                    val contact = contactFor(message.address, contacts, state.access.contacts, state.contactRevision)
                    val expanded = expandedId == message.id
                    val shape = MaterialTheme.shapes.large
                    Surface(
                        modifier = Modifier.fillMaxWidth().clip(shape).clickable(
                            enabled = enabled,
                            role = Role.Button,
                            onClickLabel = stringResource(if (expanded) R.string.sms_collapse_message else R.string.sms_expand_message),
                        ) { expandedId = if (expanded) null else message.id },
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
                                    Text(clock.format(Date(message.date)), color = colors.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelMedium)
                                }
                                Icon(
                                    painterResource(R.drawable.ic_chevron_down), contentDescription = null,
                                    modifier = Modifier.size(18.dp).rotate(if (expanded) 180f else 0f),
                                    tint = colors.onSurfaceVariant,
                                )
                            }
                            Text(
                                message.body,
                                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                                color = if (expanded) colors.onSurface else colors.onSurfaceVariant,
                                maxLines = if (expanded) Int.MAX_VALUE else 2,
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
