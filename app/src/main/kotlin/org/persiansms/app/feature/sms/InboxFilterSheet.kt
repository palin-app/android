package org.persiansms.app.feature.sms

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import java.text.Collator
import org.persiansms.app.R
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.InboxOrder
import org.persiansms.app.data.InboxReadFilter
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space

@Composable
internal fun InboxFilterMenu(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val active = state.inboxFilters != InboxFilters()
    val description = stringResource(R.string.sms_inbox_filters_active)
    IconButton(
        onClick = {
            focus.clearFocus()
            expanded = true
        },
        modifier = if (active) Modifier.semantics { stateDescription = description } else Modifier,
        colors = if (active) IconButtonDefaults.iconButtonColors(
            containerColor = colors.secondaryContainer,
            contentColor = colors.onSecondaryContainer,
        ) else IconButtonDefaults.iconButtonColors(),
    ) {
        Icon(painterResource(R.drawable.ic_filter), contentDescription = stringResource(R.string.sms_inbox_filters))
    }
    if (expanded) {
        InboxFilterSheet(state, { expanded = false }, onAction)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxFilterSheet(state: SmsUiState, onDismiss: () -> Unit, onAction: (SmsAction) -> Unit) {
    val applied = state.inboxFilters
    var sim by rememberSaveable { mutableStateOf(state.inboxPreferences?.filters?.sim) }
    var order by rememberSaveable { mutableStateOf(applied.order) }
    var read by rememberSaveable { mutableStateOf(applied.read) }
    var category by rememberSaveable { mutableStateOf(applied.category) }
    var pinnedOnly by rememberSaveable { mutableStateOf(applied.pinnedOnly) }
    val draft = InboxFilters(sim, order, read, category, pinnedOnly)
    val categoryNames = state.inboxPreferences?.categories.orEmpty()
    val locale = LocalAppLocale.current
    val categories = remember(categoryNames, locale) { categoryNames.values.distinct().sortedWith(Collator.getInstance(locale)) }
    val colors = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.surfaceContainerLow,
        sheetMaxWidth = 480.dp,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.gutter).padding(bottom = Space.medium)) {
            Text(
                stringResource(R.string.sms_inbox_filters),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(bottom = Space.medium).semantics { heading() },
            )
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.medium),
            ) {
                FilterGroup(R.string.sms_inbox_sort_order) {
                    FilterChoice(stringResource(R.string.sms_inbox_newest_first), order == InboxOrder.Newest) {
                        order = InboxOrder.Newest
                    }
                    FilterChoice(stringResource(R.string.sms_inbox_oldest_first), order == InboxOrder.Oldest) {
                        order = InboxOrder.Oldest
                    }
                }
                FilterGroup(R.string.sms_sim_access_title) {
                    FilterChoice(stringResource(R.string.sms_filter_all_sims), state.sims.none { it.id == sim }) { sim = null }
                    state.sims.forEach { option ->
                        FilterChoice(simLabel(option), sim == option.id) { sim = option.id }
                    }
                    if (state.access.available && !state.access.sims) {
                        TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }) {
                            Text(stringResource(R.string.sms_sim_access_request))
                        }
                    }
                }
                FilterGroup(R.string.sms_inbox_read_status) {
                    FilterChoice(stringResource(R.string.sms_inbox_read_all), read == InboxReadFilter.All) { read = InboxReadFilter.All }
                    FilterChoice(stringResource(R.string.sms_filter_unread), read == InboxReadFilter.Unread) { read = InboxReadFilter.Unread }
                    FilterChoice(stringResource(R.string.sms_inbox_read_only), read == InboxReadFilter.Read) { read = InboxReadFilter.Read }
                }
                if (categories.isNotEmpty()) {
                    FilterGroup(R.string.sms_thread_category) {
                        FilterChoice(stringResource(R.string.sms_thread_all_categories), category !in categories) { category = null }
                        categories.forEach { name ->
                            FilterChoice(name, category == name) { category = name }
                        }
                    }
                }
                Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainer) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = Space.touch).toggleable(
                            value = pinnedOnly, role = Role.Switch, onValueChange = { pinnedOnly = it },
                        ).padding(horizontal = Space.medium, vertical = Space.small),
                        horizontalArrangement = Arrangement.spacedBy(Space.compact),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_pin), contentDescription = null, tint = colors.primary)
                        Text(
                            stringResource(R.string.sms_inbox_pinned_only),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                        Switch(checked = pinnedOnly, onCheckedChange = null)
                    }
                }
            }
            HorizontalDivider(Modifier.padding(top = Space.medium))
            Row(
                Modifier.fillMaxWidth().padding(top = Space.small),
                horizontalArrangement = Arrangement.spacedBy(Space.small, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = {
                        sim = null
                        order = InboxOrder.Newest
                        read = InboxReadFilter.All
                        category = null
                        pinnedOnly = false
                    },
                    enabled = draft != InboxFilters(),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Text(stringResource(R.string.sms_inbox_reset_filters))
                }
                Button(
                    onClick = {
                        onAction(SmsAction.ApplyInboxFilters(draft))
                        onDismiss()
                    },
                    enabled = state.inboxPreferences != null,
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Text(stringResource(R.string.sms_thread_apply))
                }
            }
        }
    }
}

@Composable
private fun FilterGroup(@StringRes title: Int, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.medium, color = colors.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(vertical = Space.tiny).selectableGroup()) {
            Text(
                stringResource(title),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Space.medium, vertical = Space.small).semantics { heading() },
            )
            content()
        }
    }
}

@Composable
private fun FilterChoice(label: String, checked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Space.touch)
            .selectable(selected = checked, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = Space.medium, vertical = Space.tiny),
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(checked, onClick = null)
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    }
}
