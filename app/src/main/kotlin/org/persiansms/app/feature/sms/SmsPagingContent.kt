package org.persiansms.app.feature.sms

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.LoadStates
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import org.persiansms.app.R
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.Space
import org.persiansms.app.sms.SmsConversation

@Composable
internal fun <T : Any> StateFlow<SmsPagingPresentation<T>?>?.collectSmsPages(
    request: SmsPagingRequest?,
    accessGeneration: Long,
    retainInactive: Boolean = false,
): LazyPagingItems<T> {
    val presentation = this?.collectAsStateWithLifecycle()?.value
    val pending = remember {
        val idle = LoadState.NotLoading(endOfPaginationReached = false)
        kotlinx.coroutines.flow.flowOf(androidx.paging.PagingData.empty<T>(androidx.paging.LoadStates(LoadState.Loading, idle, idle)))
    }
    val pages = presentation?.takeIf {
        it.accessGeneration == accessGeneration && (it.request == request || request == null && retainInactive)
    }?.pages
    return (pages ?: pending).collectAsLazyPagingItems()
}

@OptIn(ExperimentalCoroutinesApi::class)
@Composable
internal fun StateFlow<SmsPagingPresentation<SmsConversation>?>?.collectHomeSmsPages(
    request: InboxOptions?,
    accessGeneration: Long,
    active: Boolean,
): LazyPagingItems<SmsConversation> {
    val presentation = this?.collectAsStateWithLifecycle()?.value
    val binding = rememberUpdatedState(presentation?.takeIf {
        active && it.request == request && it.accessGeneration == accessGeneration
    }?.pages)
    val scope = remember(request) { request?.copy(pinned = emptySet()) }
    val pages = remember(scope, accessGeneration) {
        flow<PagingData<SmsConversation>> {
            if (binding.value == null) {
                val idle = LoadState.NotLoading(endOfPaginationReached = false)
                emit(PagingData.empty(LoadStates(LoadState.Loading, idle, idle)))
            }
            emitAll(snapshotFlow { binding.value }.filterNotNull().distinctUntilChanged().flatMapLatest { it })
        }
    }
    return pages.collectAsLazyPagingItems()
}

internal fun <T> duplicateRowIndices(rows: List<T>, id: (T) -> Long): Set<Int> = buildSet {
    val seen = androidx.collection.MutableLongSet(rows.size)
    rows.forEachIndexed { index, row -> if (!seen.add(id(row))) add(index) }
}

internal fun LazyPagingItems<*>.isLoadingFirstPage(): Boolean =
    itemCount == 0 && loadState.refresh is LoadState.Loading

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
internal fun ResetListOnChange(list: LazyListState, value: String, enabled: Boolean = true) {
    var previous by rememberSaveable { mutableStateOf(value) }
    LaunchedEffect(list, value, enabled) {
        if (enabled && previous != value) {
            list.scrollToItem(0)
            previous = value
        }
    }
}

@Composable
internal fun ErrorRow(onRetry: () -> Unit) {
    AppPanel {
        Column(Modifier.fillMaxWidth().padding(Space.medium)) {
            Text(stringResource(R.string.sms_read_error), color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = onRetry) { Text(stringResource(R.string.sms_retry)) }
        }
    }
}
