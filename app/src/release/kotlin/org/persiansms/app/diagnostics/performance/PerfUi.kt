@file:Suppress("UNUSED_PARAMETER")

package org.persiansms.app.diagnostics.performance

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.paging.compose.LazyPagingItems

@Composable internal inline fun PerfScreen(name: String) = Unit
@Composable internal inline fun PerfSurface(name: String, visible: Boolean = true) = Unit
@Composable internal inline fun PerfAnimation(name: String, idle: () -> Boolean) = Unit

@Composable
internal inline fun <T : Any> PerfList(
    name: String,
    list: LazyListState,
    items: LazyPagingItems<T>,
    ready: Boolean,
    key: (T) -> Long,
) = Unit

