package org.persiansms.app.diagnostics.performance

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun PerfScreen(name: String) {
    SideEffect { Perf.screen(name) }
}

@Composable
internal fun PerfSurface(name: String, visible: Boolean = true) {
    if (LocalPerfRecording.current == null || !visible) return
    DisposableEffect(name) {
        val span = PerformanceRecorder.begin(name, null)
        onDispose { span?.finish("closed") }
    }
}

@Composable
internal fun PerfAnimation(name: String, idle: () -> Boolean) {
    if (LocalPerfRecording.current == null) return
    val current by rememberUpdatedState(idle)
    LaunchedEffect(name) {
        var span: PerformanceRecorder.Span? = null
        try {
            snapshotFlow { current() }.collect { settled ->
                if (settled) {
                    span?.finish("complete")
                    span = null
                } else if (span == null) {
                    span = PerformanceRecorder.begin(name, null)
                }
            }
        } finally {
            span?.finish("cancelled")
        }
    }
}

@Composable
internal fun <T : Any> PerfList(
    name: String,
    list: LazyListState,
    items: LazyPagingItems<T>,
    ready: Boolean,
    key: (T) -> Long,
) {
    val mode = LocalPerfRecording.current ?: return
    val rowKey by rememberUpdatedState(key)
    LaunchedEffect(name, ready) {
        if (ready) Perf.event("$name.content_ready", items.itemCount)
    }
    LaunchedEffect(name, items) {
        snapshotFlow { items.loadState }.collect { state ->
            Perf.event("$name.refresh_state", status = state.refresh.perfStatus())
            Perf.event("$name.append_state", status = state.append.perfStatus())
            Perf.event("$name.prepend_state", status = state.prepend.perfStatus())
        }
    }
    LaunchedEffect(name, items) {
        snapshotFlow { items.itemSnapshotList }.collect { Perf.event("$name.items_available", it.items.size) }
    }
    LaunchedEffect(name, list, items, mode) {
        var interaction = 0L
        var dragging = false
        var dragSeen = false
        var flingReported = false
        var started = 0L
        launch {
            list.interactionSource.interactions.collect { drag ->
                when (drag) {
                    is DragInteraction.Start -> {
                        dragging = true
                        dragSeen = true
                        if (interaction != 0L) PerformanceRecorder.scroll(name, interaction, "drag")
                    }
                    is DragInteraction.Stop, is DragInteraction.Cancel -> {
                        dragging = false
                        if (interaction != 0L) PerformanceRecorder.scroll(name, interaction, "fling")
                    }
                    else -> Unit
                }
            }
        }
        launch {
            snapshotFlow { list.isScrollInProgress }.collect { moving ->
                if (moving) {
                    interaction = PerformanceRecorder.interactionId()
                    started = perfNow()
                    PerformanceRecorder.scroll(name, interaction, if (dragging) "drag" else "scroll")
                    PerformanceRecorder.event("scroll.start", id = interaction)
                } else if (interaction != 0L) {
                    PerformanceRecorder.event("scroll.end", duration = perfNow() - started, id = interaction)
                    PerformanceRecorder.scroll(name, 0, "idle")
                    interaction = 0L
                    dragSeen = false
                    flingReported = false
                }
            }
        }
        var viewportWait: PerformanceRecorder.ViewportWait? = null
        try {
            if (mode == PerfMode.Lightweight) kotlinx.coroutines.awaitCancellation()
            var previousAt = perfNow()
            var previousIndex = list.firstVisibleItemIndex
            var previousOffset = list.firstVisibleItemScrollOffset
            var visible = emptySet<Long>()
            while (true) {
                val now = perfNow()
                val layout = list.layoutInfo.visibleItemsInfo
                val page = items.itemSnapshotList.items
                val load = items.loadState
                val firstKey = page.firstOrNull()?.let(rowKey)
                val lastKey = page.lastOrNull()?.let(rowKey)
                val atPrepend = firstKey != null && layout.any { it.key == firstKey }
                val atAppend = lastKey != null && layout.any { it.key == lastKey }
                val nextWait = (page.isEmpty() && load.refresh is LoadState.Loading) ||
                    (atPrepend && load.prepend is LoadState.Loading) || (atAppend && load.append is LoadState.Loading)
                if (nextWait) {
                    if (viewportWait == null) viewportWait = PerformanceRecorder.beginViewportWait()
                } else {
                    viewportWait?.end()
                    viewportWait = null
                }
                val index = list.firstVisibleItemIndex
                val offset = list.firstVisibleItemScrollOffset
                if (interaction != 0L) {
                    val state = when {
                        dragging -> "drag"
                        dragSeen -> "fling"
                        else -> "settling"
                    }
                    if (state == "fling" && !flingReported) {
                        flingReported = true
                        PerformanceRecorder.event("scroll.fling_estimate", id = interaction)
                    }
                    PerformanceRecorder.scroll(name, interaction, state)
                    val averageSize = layout.map { it.size }.average().takeIf(Double::isFinite) ?: 0.0
                    val delta = (index - previousIndex) * averageSize + offset - previousOffset
                    val velocity = (delta * 1_000_000_000 / (now - previousAt).coerceAtLeast(1)).toInt()
                    val current = layout.mapNotNullTo(HashSet()) { it.key as? Long }
                    val entered = current.count { it !in visible }
                    PerformanceRecorder.event(
                        "scroll.viewport", entered,
                        extra = "first=${layout.firstOrNull()?.index ?: -1} last=${layout.lastOrNull()?.index ?: -1} " +
                            "velocity_px_s_estimate=$velocity direction=${delta.compareTo(0.0)} " +
                            "unloaded_prepend=${atPrepend && !load.prepend.endOfPaginationReached} " +
                            "unloaded_append=${atAppend && !load.append.endOfPaginationReached}",
                        id = interaction,
                    )
                    visible = current
                } else {
                    visible = layout.mapNotNullTo(HashSet()) { it.key as? Long }
                }
                previousAt = now
                previousIndex = index
                previousOffset = offset
                delay(120)
            }
        } finally {
            viewportWait?.end(disposed = true)
            if (interaction != 0L) {
                PerformanceRecorder.event("scroll.end", status = "disposed", duration = perfNow() - started, id = interaction)
                PerformanceRecorder.scroll(name, 0, "idle")
            }
        }
    }
}

private fun LoadState.perfStatus(): String = when (this) {
    is LoadState.Loading -> "loading"
    is LoadState.Error -> "error"
    is LoadState.NotLoading -> if (endOfPaginationReached) "complete" else "idle"
}

