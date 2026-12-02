package org.persiansms.app.feature.sms

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.Space

@Composable
internal fun SpamListControls(
    state: SmsUiState,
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
            InboxFilterMenu(state, onAction)
            SmsIconButton(R.drawable.ic_settings, R.string.sms_spam_tools, onTools)
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
    ) {
        Row(
            Modifier.selectableGroup().padding(Space.tiny),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            val changeMode = { onAction(SmsAction.ToggleSpamListMode) }
            SpamListMode(
                R.string.sms_spam_show_conversations, R.drawable.ic_chat_tab, !state.spamByMessage,
                Modifier.weight(1f), changeMode,
            )
            SpamListMode(
                R.string.sms_spam_show_messages, R.drawable.ic_thread_category, state.spamByMessage,
                Modifier.weight(1f), changeMode,
            )
        }
    }
}

@Composable
private fun SpamListMode(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    selected: Boolean,
    modifier: Modifier,
    onChange: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        modifier = modifier.clip(shape).selectable(selected, role = Role.Tab) { if (!selected) onChange() },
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
