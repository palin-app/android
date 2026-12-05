package org.persiansms.app.data.sms

import androidx.paging.InvalidatingPagingSourceFactory
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import org.persiansms.app.BuildConfig
import org.persiansms.app.diagnostics.performance.Perf
import org.persiansms.app.diagnostics.performance.perfAsync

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
    config: PagingConfig = smsPagingConfig,
    create: () -> PagingSource<K, T>,
): Flow<PagingData<T>> = channelFlow {
    val factory = InvalidatingPagingSourceFactory(create)
    launch { changes.collect { factory.invalidate() } }
    Pager(config, initialKey, factory).flow.collect { send(it) }
}

internal data class SeekWindow<out T : Any>(val rows: List<T>, val hasMore: Boolean = false) {
    fun continuesAfter(size: Int): Boolean = hasMore || rows.size > size
}

internal class SeekPagingSource<K : Any, T : Any>(
    private val keyOf: (T) -> K,
    private val read: suspend (boundary: K?, newer: Boolean, inclusive: Boolean, limit: Int) -> SeekWindow<T>,
) : PagingSource<K, T>() {
    override fun getRefreshKey(state: PagingState<K, T>): K? =
        state.anchorPosition?.let(state::closestItemToPosition)?.let(keyOf)

    override suspend fun load(params: LoadParams<K>): LoadResult<K, T> = try {
        val operation = if (BuildConfig.DEBUG) when (params) {
            is LoadParams.Refresh -> "paging.refresh"
            is LoadParams.Append -> "paging.append"
            is LoadParams.Prepend -> "paging.prepend"
        } else ""
        perfAsync(operation, { (it as? LoadResult.Page<K, T>)?.data?.size }) { withContext(Dispatchers.IO) { readPage(params) } }
    } catch (error: Exception) {
        if (error is CancellationException) throw error
        if (invalid) LoadResult.Invalid() else LoadResult.Error(error)
    }

    private suspend fun readPage(params: LoadParams<K>): LoadResult<K, T> {
        val size = params.loadSize.coerceAtMost(smsPagingConfig.initialLoadSize)
        val boundary = params.key
        val page: LoadResult.Page<K, T> = when (params) {
            is LoadParams.Refresh -> {
                val half = size / 2
                val ahead = if (boundary == null) SeekWindow<T>(emptyList()) else read(boundary, true, false, half + 1)
                val newer = ahead.rows.take(half).asReversed()
                val remaining = size - newer.size
                val behind = read(boundary, false, true, remaining + 1)
                val items = newer + behind.rows.take(remaining)
                LoadResult.Page(
                    data = items,
                    prevKey = items.firstOrNull()?.takeIf { ahead.continuesAfter(half) }?.let(keyOf),
                    nextKey = items.lastOrNull()?.takeIf { behind.continuesAfter(remaining) }?.let(keyOf),
                )
            }
            is LoadParams.Append -> {
                val window = read(boundary, false, false, size + 1)
                val items = window.rows.take(size)
                LoadResult.Page(
                    items,
                    items.firstOrNull()?.let(keyOf),
                    items.lastOrNull()?.takeIf { window.continuesAfter(size) }?.let(keyOf),
                )
            }
            is LoadParams.Prepend -> {
                val window = read(boundary, true, false, size + 1)
                val items = window.rows.take(size).asReversed()
                LoadResult.Page(
                    items,
                    items.firstOrNull()?.takeIf { window.continuesAfter(size) }?.let(keyOf),
                    items.lastOrNull()?.let(keyOf),
                )
            }
        }
        if (invalid) {
            Perf.event("paging.invalidated")
            return LoadResult.Invalid()
        }
        return page
    }
}
