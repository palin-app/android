package org.persiansms.app.feature.sms

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsKey
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.key as smsKey

private data class VisibleMessages(
    val newest: SmsKey?,
    val viewportReady: Boolean,
    val atStart: Boolean,
    val scrolling: Boolean,
    val unread: List<SmsKey>,
)

@Composable
internal fun ObserveVisibleMessages(
    request: ThreadOptions,
    messages: LazyPagingItems<SmsMessageRow>,
    list: LazyListState,
    confirmedReads: Set<SmsKey>,
    onAction: (SmsAction) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val dispatch by rememberUpdatedState(onAction)
    val acknowledged by rememberUpdatedState(confirmedReads)
    LaunchedEffect(lifecycle, request, messages, list) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastUnread = emptyList<SmsKey>()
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
                var unread: MutableList<SmsKey>? = null
                val read = acknowledged
                for (item in layout.visibleItemsInfo) {
                    val index = item.index - prependRow - retryRow
                    val row = page.getOrNull(index) ?: continue
                    if (row.id != item.key || row.read || row.delivery != SmsDelivery.Received) continue
                    val key = row.smsKey
                    if (key in read) continue
                    val pending = unread ?: ArrayList<SmsKey>().also { unread = it }
                    pending.add(key)
                }
                VisibleMessages(
                    newest = page.firstOrNull()?.smsKey?.takeIf {
                        request.query.isBlank() && messages.loadState.prepend.endOfPaginationReached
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
                    if (fresh.isNotEmpty()) dispatch(SmsAction.MessagesVisible(request, fresh))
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
