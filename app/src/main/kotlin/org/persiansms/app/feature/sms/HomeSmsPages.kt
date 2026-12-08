package org.persiansms.app.feature.sms

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.paging.PagingData
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import org.persiansms.app.sms.SmsConversation

internal typealias HomeSmsPageLoader = (InboxOptions, StateFlow<Boolean>, CoroutineScope) -> Flow<PagingData<SmsConversation>>

internal data class HomeSmsPages(
    val inbox: LazyPagingItems<SmsConversation>?,
    val spam: LazyPagingItems<SmsConversation>?,
    val warming: State<Boolean>? = null,
)

private class HomeTabPages(val items: LazyPagingItems<SmsConversation>, val enabled: MutableStateFlow<Boolean>)

@Composable
internal fun collectHomeSmsPages(
    state: SmsUiState,
    visible: HomeSmsTab?,
    load: HomeSmsPageLoader?,
): HomeSmsPages {
    if (load == null) return HomeSmsPages(null, null)
    val pending = remember { emptyFlow<PagingData<SmsConversation>>() }.collectAsLazyPagingItems()
    if (!state.access.read || state.inboxPreferences == null) return HomeSmsPages(pending, pending)
    val inbox = state.homeSmsTab(false)
    val spam = state.homeSmsTab(true)
    val tabs = state.homeSmsTabs().associateWith { tab ->
        key(tab, state.readAccessGeneration) { collectHomeTab(state.inboxPagingRequest(tab), load) }
    }
    val inboxSearch = key("inbox-search", state.readAccessGeneration) { collectHomeSearch(state, inbox, load) }
    val spamSearch = key("spam-search", state.readAccessGeneration) { collectHomeSearch(state, spam, load) }
    val inboxPages = inboxSearch ?: tabs[inbox]
    val spamPages = spamSearch ?: tabs[spam]
    val active = when (visible) {
        null -> null
        inbox -> inboxPages
        spam -> spamPages
        else -> null
    }
    val current = rememberUpdatedState(Triple(tabs.values.filterNotNull(), active, listOfNotNull(inboxSearch, spamSearch)))
    val warming = remember { derivedStateOf { current.value.first.any { it.items.isLoadingFirstPage() } } }
    LaunchedEffect(state.readAccessGeneration) {
        snapshotFlow {
            val (baseTabs, selected, searches) = current.value
            // No hidden tab issues access hints. Let one complete its initial refresh at a time.
            val warm = if (selected != null && selected in baseTabs && !selected.items.isLoadingFirstPage()) {
                baseTabs.firstOrNull { it !== selected && it.items.isLoadingFirstPage() }
            } else null
            (baseTabs + searches).associate {
                it.enabled to (it === selected || it === warm)
            }
        }.collect { gates -> gates.forEach { (gate, enabled) -> gate.value = enabled } }
    }
    return HomeSmsPages(inboxPages?.items ?: pending, spamPages?.items ?: pending, warming)
}

@Composable
private fun collectHomeSearch(state: SmsUiState, tab: HomeSmsTab, load: HomeSmsPageLoader): HomeTabPages? =
    collectHomeTab(state.inboxPagingRequest(tab, search = true)?.takeIf { it.query.isNotBlank() }, load)

@OptIn(ExperimentalCoroutinesApi::class)
@Composable
private fun collectHomeTab(options: InboxOptions?, load: HomeSmsPageLoader): HomeTabPages? {
    if (options == null) return null
    val binding = rememberUpdatedState(options)
    val loader = rememberUpdatedState(load)
    // A pin change refreshes this presenter without clearing the already displayed rows.
    val identity = remember(options) { options.copy(pinned = emptySet()) }
    val enabled = remember(identity) { MutableStateFlow(false) }
    val pages = remember(identity) {
        snapshotFlow { binding.value }.flatMapLatest { request ->
            flow {
                enabled.first { it }
                if (request.query.isNotBlank()) delay(60)
                coroutineScope { emitAll(loader.value(request, enabled, this)) }
            }
        }
    }
    val items = pages.collectAsLazyPagingItems()
    return remember(items, enabled) { HomeTabPages(items, enabled) }
}
