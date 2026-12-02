package org.persiansms.app.feature.sms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.flow.Flow
import org.persiansms.app.R
import org.persiansms.app.design.EmptyState
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.LoadingListPlaceholder
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.SlidingSheet
import org.persiansms.app.design.Space
import org.persiansms.app.design.primaryButtonColors
import org.persiansms.app.design.UnicodeTextField
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation

@Composable
internal fun FolderConversationPicker(
    picker: FolderPicker,
    pages: Flow<PagingData<SmsConversation>>,
    contacts: SmsContacts?,
    contactsAllowed: Boolean,
    contactRevision: Long,
    categories: Map<Long, String>,
    onAction: (SmsAction) -> Unit,
) {
    val conversations = pages.collectAsLazyPagingItems()
    val page = conversations.itemSnapshotList
    val scroll = rememberLazyListState()
    ResetListOnChange(scroll, picker.query)
    val updating = page.items.firstOrNull()?.let { it.searchQuery != picker.query } == true
    val refresh = conversations.loadState.refresh
    val waiting = page.items.isEmpty() && refresh !is LoadState.Error && !conversations.loadState.append.endOfPaginationReached
    val showEmpty = page.items.isEmpty() && !updating && !waiting && refresh !is LoadState.Error
    val locked = picker.saving || picker.saved
    val dismiss = { onAction(SmsAction.CloseFolderPicker) }
    val moveOtherFolders = picker.selected.any { id -> categories[id]?.let { it != picker.folder } == true }
    SlidingSheet(
        onDismiss = dismiss,
        gesturesEnabled = !locked,
        dismissOnOutside = !locked,
        onBack = if (locked) ({}) else null,
        showDragHandle = true,
    ) { open, dismissThen ->
        val enabled = open && !locked
        LaunchedEffect(picker.saved) {
            if (picker.saved) dismissThen {}
        }
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.86f)) {
            SheetHeader(
                R.string.sms_folder_add_conversations,
                onClose = { dismissThen {} },
                enabled = enabled,
            )
            UnicodeTextField(
                value = picker.query,
                onValueChange = { onAction(SmsAction.SearchFolderPicker(it)) },
                label = stringResource(R.string.sms_search),
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.medium),
                kind = InputKind.Search,
                enabled = enabled,
            )
            val background = MaterialTheme.colorScheme.background
            val listFade = if (LocalAppDarkTheme.current) Modifier.drawWithCache {
                val fadeHeight = minOf(Space.compact.toPx(), size.height)
                val fade = Brush.verticalGradient(
                    colors = listOf(background.copy(alpha = 0.9f), Color.Transparent),
                    endY = fadeHeight,
                )
                onDrawWithContent {
                    drawContent()
                    if (fadeHeight > 0) drawRect(fade, size = Size(size.width, fadeHeight))
                }
            } else Modifier
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).padding(top = Space.compact).then(listFade),
                state = scroll,
                contentPadding = PaddingValues(start = Space.medium, end = Space.medium, top = Space.tiny, bottom = Space.small),
                verticalArrangement = if (showEmpty) Arrangement.Center else Arrangement.spacedBy(Space.tiny),
            ) {
                when {
                    updating || waiting ->
                        item("loading") { LoadingListPlaceholder() }
                    page.items.isEmpty() && refresh is LoadState.Error ->
                        item("retry") { ErrorRow(conversations::retry) }
                    showEmpty -> item("empty", "empty") {
                        val hasQuery = picker.query.isNotBlank()
                        EmptyState(
                            icon = if (hasQuery) R.drawable.ic_search else R.drawable.ic_thread_category,
                            title = stringResource(
                                if (hasQuery) R.string.sms_folder_search_empty else R.string.sms_folder_no_available_conversations,
                            ),
                            description = if (hasQuery) stringResource(R.string.sms_search_hint) else null,
                        )
                    }
                    else -> {
                        pagingBoundary(conversations, newer = true)
                        items(
                            page.size,
                            key = { index -> page[index]?.listId ?: "placeholder-$index" },
                            contentType = { "conversation" },
                        ) { index ->
                            val row = (if (conversations.itemSnapshotList === page) conversations[index] else page[index])
                                ?: return@items
                            val thread = row.latest
                            val category = categories[thread.threadId]
                            if (category != picker.folder) {
                                val contact = contactFor(thread.address, contacts, contactsAllowed, contactRevision)
                                val checked = thread.threadId in picker.selected
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = if (checked) MaterialTheme.colorScheme.secondaryContainer
                                    else MaterialTheme.colorScheme.surfaceContainer,
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth().heightIn(min = Space.touch)
                                            .toggleable(checked, enabled = enabled, role = Role.Checkbox) {
                                                onAction(SmsAction.ToggleFolderPickerThread(thread.threadId))
                                            }
                                            .padding(horizontal = Space.compact, vertical = Space.small),
                                        horizontalArrangement = Arrangement.spacedBy(Space.compact),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        SmsAvatar(contact, size = Space.large)
                                        Column(Modifier.weight(1f)) {
                                            SmsIdentity(contact, thread.address)
                                            Text(
                                                category?.let { stringResource(R.string.sms_folder_current_location, it) } ?: thread.body,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Checkbox(checked, onCheckedChange = null, enabled = enabled)
                                    }
                                }
                            }
                        }
                        pagingBoundary(conversations, newer = false)
                    }
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Space.medium).padding(bottom = Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.tiny),
            ) {
                if (moveOtherFolders) {
                    Text(
                        stringResource(R.string.sms_folder_move_notice),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (picker.saveFailed) {
                    Text(stringResource(R.string.settings_write_error), color = MaterialTheme.colorScheme.error)
                }
                InlineLoadingProgress(picker.saving)
                Button(
                    onClick = { onAction(SmsAction.ConfirmFolderPicker) },
                    colors = primaryButtonColors(),
                    enabled = enabled && picker.selected.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch),
                ) {
                    val count = picker.selected.size
                    Text(
                        if (count == 0) stringResource(R.string.sms_folder_add_conversations)
                        else pluralStringResource(R.plurals.sms_folder_add_selected, count, localizedNumber(count)),
                    )
                }
            }
        }
    }
}
