package org.persiansms.app.feature.sms

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import org.persiansms.app.R
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.inbox.InboxControlsState

@Composable
internal fun SpamListControls(
    state: InboxControlsState,
    listState: LazyListState,
    searching: Boolean,
    onSearch: () -> Unit,
    onTools: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
    ) {
        Row(
            Modifier.padding(start = Space.medium, end = Space.tiny),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val sim = state.sims.firstOrNull { it.id == state.inboxFilters.sim }
            Text(
                if (sim == null) stringResource(R.string.sms_spam_list_scope_all)
                else stringResource(R.string.sms_sim_slot, localizedNumber(sim.slot + 1)),
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurfaceVariant,
            )
            SmsIconButton(
                if (searching) R.drawable.ic_close else R.drawable.ic_search,
                if (searching) R.string.sms_close_search else R.string.sms_search,
                onSearch,
            )
            InboxFilterMenu(state.inboxFilters, state.foldersEnabled, onAction, sims = state.sims, showOrder = false)
            SmsIconButton(R.drawable.ic_tools, R.string.sms_spam_tools, onTools)
        }
    }
    ScrollAwareSpamListMode(state.spamByMessage, listState) { onAction(SmsAction.ToggleSpamListMode) }
}

@Composable
private fun ScrollAwareSpamListMode(byMessage: Boolean, listState: LazyListState, onChange: () -> Unit) {
    val active = LocalInboxPresentationActive.current?.value != false
    val visible = produceState(true, listState, active) {
        if (!active) return@produceState
        snapshotFlow { listState.isScrollInProgress }.collectLatest { scrolling ->
            if (!scrolling) delay(100)
            value = !scrolling
        }
    }.value
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(
            animationSpec = tween(AppMotion.layoutMillis, easing = AppMotion.enter),
            expandFrom = Alignment.Top,
        ) + fadeIn(tween(AppMotion.feedbackMillis, easing = AppMotion.standard)),
        exit = shrinkVertically(
            animationSpec = tween(AppMotion.feedbackMillis, easing = AppMotion.standard),
            shrinkTowards = Alignment.Top,
        ) + fadeOut(tween(110, easing = AppMotion.standard)),
    ) {
        SpamListModeSelector(byMessage, visible, onChange)
    }
}

@Composable
private fun SpamListModeSelector(byMessage: Boolean, enabled: Boolean, onChange: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accessibility = if (enabled) Modifier else Modifier.clearAndSetSemantics { hideFromAccessibility() }
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = Space.small).then(accessibility),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
    ) {
        Row(
            Modifier.selectableGroup().padding(Space.tiny),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            SpamListMode(
                R.string.sms_spam_show_conversations, R.drawable.ic_chat_tab, !byMessage, enabled,
                Modifier.weight(1f), onChange,
            )
            SpamListMode(
                R.string.sms_spam_show_messages, R.drawable.ic_thread_category, byMessage, enabled,
                Modifier.weight(1f), onChange,
            )
        }
    }
}

@Composable
private fun SpamListMode(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onChange: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = modifier.clip(shape).selectable(selected, enabled = enabled, role = Role.Tab) { if (!selected) onChange() },
        shape = shape,
        color = if (selected) colors.tertiaryContainer else colors.surfaceContainerLow,
        contentColor = if (selected) colors.onTertiaryContainer else colors.onSurfaceVariant,
    ) {
        Row(
            Modifier.heightIn(min = Space.touch).padding(horizontal = Space.small, vertical = Space.tiny),
            horizontalArrangement = Arrangement.spacedBy(Space.small, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}
