package org.persiansms.app.data.sms

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

internal val smsPagingConfig = PagingConfig(
    pageSize = 30,
    initialLoadSize = 60,
    prefetchDistance = 10,
    maxSize = 180,
    enablePlaceholders = false,
)

internal fun <K : Any, T : Any> seekPages(
    changes: Flow<Unit>,
    initialKey: K? = null,
    create: () -> PagingSource<K, T>,
): Flow<PagingData<T>> = channelFlow {
    val factory = InvalidatingPagingSourceFactory(create)
    launch { changes.collect { factory.invalidate() } }
    Pager(smsPagingConfig, initialKey, factory).flow.collect { send(it) }
}

internal class SeekPagingSource<K : Any, T : Any>(
    private val keyOf: (T) -> K,
    private val preferredRefreshKey: () -> K? = { null },
    private val read: suspend (boundary: K?, newer: Boolean, inclusive: Boolean, limit: Int) -> List<T>,
) : PagingSource<K, T>() {
    override fun getRefreshKey(state: PagingState<K, T>): K? =
        preferredRefreshKey() ?: state.anchorPosition?.let(state::closestItemToPosition)?.let(keyOf)

    override suspend fun load(params: LoadParams<K>): LoadResult<K, T> = try {
        val size = params.loadSize.coerceAtMost(smsPagingConfig.initialLoadSize)
        val boundary = params.key
        val page = when (params) {
            is LoadParams.Refresh -> {
                val half = size / 2
                val ahead = if (boundary == null) emptyList() else read(boundary, true, false, half + 1)
                val newer = ahead.take(half).asReversed()
                val remaining = size - newer.size
                val behind = read(boundary, false, true, remaining + 1)
                val items = newer + behind.take(remaining)
                LoadResult.Page(
                    data = items,
                    prevKey = items.firstOrNull()?.takeIf { ahead.size > half }?.let(keyOf),
                    nextKey = items.lastOrNull()?.takeIf { behind.size > remaining }?.let(keyOf),
                )
            }
            is LoadParams.Append -> {
                val rows = read(boundary, false, false, size + 1)
                val items = rows.take(size)
                LoadResult.Page(
                    items,
                    items.firstOrNull()?.let(keyOf),
                    items.lastOrNull()?.takeIf { rows.size > size }?.let(keyOf),
                )
            }
            is LoadParams.Prepend -> {
                val rows = read(boundary, true, false, size + 1)
                val items = rows.take(size).asReversed()
                LoadResult.Page(
                    items,
                    items.firstOrNull()?.takeIf { rows.size > size }?.let(keyOf),
                    items.lastOrNull()?.let(keyOf),
                )
            }
        }
        if (invalid) LoadResult.Invalid() else page
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        if (invalid) LoadResult.Invalid() else LoadResult.Error(error)
    }
}
