package org.persiansms.app.data.sms

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import org.persiansms.app.BuildConfig
import org.persiansms.app.diagnostics.performance.Perf
import org.persiansms.app.diagnostics.performance.perfAsync
import org.persiansms.app.sms.SmsChange
import org.persiansms.app.sms.SmsChangeOrigin
import org.persiansms.app.sms.SmsChangeType
import java.util.concurrent.atomic.AtomicReference

internal val smsPagingConfig = PagingConfig(
    pageSize = 30,
    initialLoadSize = 60,
    prefetchDistance = 10,
    maxSize = 180,
    enablePlaceholders = false,
)

internal fun <K : Any, T : Any> seekPages(
    changes: Flow<SmsChange>,
    initialKey: K? = null,
    config: PagingConfig = smsPagingConfig,
    create: () -> SeekPagingSource<K, T>,
): Flow<PagingData<T>> = channelFlow {
    val activeSource = AtomicReference<SeekPagingSource<K, T>>()
    launch(start = CoroutineStart.UNDISPATCHED) {
        changes.collect { change ->
            if (!change.isInitial) activeSource.get()?.invalidateFor(change)
        }
    }
    try {
        Pager(config, initialKey) { create().also(activeSource::set) }.flow.collect { send(it) }
    } finally {
        activeSource.getAndSet(null)?.invalidate()
    }
}

internal data class SeekWindow<out T : Any>(val rows: List<T>, val hasMore: Boolean = false) {
    fun continuesAfter(size: Int): Boolean = hasMore || rows.size > size
}

internal class PagingLoadPause : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<PagingLoadPause>
    var paused = false
}

internal class SeekPagingSource<K : Any, T : Any>(
    private val keyOf: (T) -> K,
    private val awaitReady: (suspend () -> Unit)? = null,
    private val read: suspend (boundary: K?, newer: Boolean, inclusive: Boolean, limit: Int) -> SeekWindow<T>,
) : PagingSource<K, T>() {
    override fun getRefreshKey(state: PagingState<K, T>): K? =
        state.anchorPosition?.let(state::closestItemToPosition)?.let(keyOf)

    private val invalidationReason = AtomicReference<String>()

    fun invalidateFor(change: SmsChange) {
        if (invalid) return
        if (BuildConfig.DEBUG && Perf.isEnabled()) {
            val reason = when (change.type) {
                SmsChangeType.Routing -> "archive_routing"
                SmsChangeType.ReadStatus -> "app_read_status"
                SmsChangeType.Inserted -> "provider_insert"
                SmsChangeType.Updated -> "provider_update"
                SmsChangeType.Deleted -> "provider_delete"
                SmsChangeType.Sent -> "app_send"
                else -> when {
                    change.origin == SmsChangeOrigin.Mixed -> "combined_changes"
                    change.threadIds != null -> "provider_scoped"
                    else -> "provider_unscoped"
                }
            }
            if (invalidationReason.compareAndSet(null, reason)) Perf.counter("paging.invalidation", status = reason)
        }
        invalidate()
    }

    override suspend fun load(params: LoadParams<K>): LoadResult<K, T> {
        val operation = if (BuildConfig.DEBUG) when (params) {
            is LoadParams.Refresh -> "paging.refresh"
            is LoadParams.Append -> "paging.append"
            is LoadParams.Prepend -> "paging.prepend"
        } else ""
        val pause = if (awaitReady != null && BuildConfig.DEBUG && Perf.isEnabled()) PagingLoadPause() else null
        return try {
            perfAsync(
                operation,
                count = { (it as? LoadResult.Page<K, T>)?.data?.size },
                outcome = { result ->
                    when (result) {
                        is LoadResult.Page -> if (pause?.paused == true) "paused" else "ok"
                        is LoadResult.Invalid -> "invalidated"
                        is LoadResult.Error -> "error"
                    }
                },
            ) {
                withContext(Dispatchers.IO + (pause ?: EmptyCoroutineContext)) {
                    coroutineScope {
                        val load = coroutineContext.job
                        val cancel = { load.cancel(CancellationException("Paging source invalidated")) }
                        registerInvalidatedCallback(cancel)
                        try {
                            ensureActive()
                            awaitReady?.invoke()
                            val page = readPage(params)
                            awaitReady?.invoke()
                            ensureActive()
                            page
                        } finally {
                            unregisterInvalidatedCallback(cancel)
                        }
                    }
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException) {
                if (BuildConfig.DEBUG && Perf.isEnabled() && params is LoadParams.Refresh) {
                    val reason = invalidationReason.get() ?: if (invalid) "source_invalidated" else "request_cancelled"
                    Perf.counter("paging.refresh_cancelled", status = reason)
                }
                throw error
            }
            if (invalid) LoadResult.Invalid() else LoadResult.Error(error)
        }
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
        return if (invalid) LoadResult.Invalid() else page
    }
}
