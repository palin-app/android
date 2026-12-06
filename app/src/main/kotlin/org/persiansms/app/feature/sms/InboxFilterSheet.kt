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
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.AppSwitchIndicator
import org.persiansms.app.data.InboxFilters
import org.persiansms.app.data.InboxOrder
import org.persiansms.app.data.InboxReadFilter
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.SlidingSheet
import org.persiansms.app.design.Space
import org.persiansms.app.design.primaryButtonColors
import org.persiansms.app.design.unreadBadgeColor

internal enum class MarkAllReadState { Available, Running, Unavailable }

@Composable
internal fun InboxFilterMenu(
    filters: InboxFilters,
    filtersEnabled: Boolean,
    onAction: (SmsAction) -> Unit,
    markAllRead: MarkAllReadState? = null,
    showOrder: Boolean = true,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val count = (if (showOrder && filters.order != InboxOrder.Newest) 1 else 0) +
        (if (filters.read != InboxReadFilter.All) 1 else 0) + (if (filters.pinnedOnly) 1 else 0)
    val active = count > 0
    val number = localizedNumber(count)
    val description = stringResource(R.string.sms_inbox_filters_active, number)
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
        BadgedBox(badge = {
            if (active) {
                Badge(
                    modifier = Modifier.clearAndSetSemantics {},
                    containerColor = unreadBadgeColor(),
                    contentColor = Color.White,
                ) { Text(number) }
            }
        }) {
            Icon(painterResource(R.drawable.ic_filter), contentDescription = stringResource(R.string.sms_inbox_filters))
        }
    }
    if (expanded && inboxOverlayActive { expanded = false }) {
        InboxFilterSheet(filters, filtersEnabled, markAllRead, showOrder, { expanded = false }, onAction)
    }
}

@Composable
private fun InboxFilterSheet(
    applied: InboxFilters,
    filtersEnabled: Boolean,
    markAllRead: MarkAllReadState?,
    showOrder: Boolean,
    onDismiss: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    var order by rememberSaveable { mutableStateOf(applied.order) }
    var read by rememberSaveable { mutableStateOf(applied.read) }
    var pinnedOnly by rememberSaveable { mutableStateOf(applied.pinnedOnly) }
    val draft = InboxFilters(order = order, read = read, pinnedOnly = pinnedOnly)
    val colors = MaterialTheme.colorScheme

    SlidingSheet(onDismiss, maxWidth = 480.dp, showDragHandle = true) { enabled, dismissThen ->
        SheetHeader(R.string.sms_inbox_filters, onClose = { dismissThen {} }, enabled = enabled)
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.medium).padding(bottom = Space.medium)) {
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.medium),
            ) {
                if (showOrder) {
                    FilterGroup(R.string.sms_inbox_sort_order) {
                        FilterChoice(stringResource(R.string.sms_inbox_newest_first), order == InboxOrder.Newest) {
                            order = InboxOrder.Newest
                        }
                        FilterChoice(stringResource(R.string.sms_inbox_oldest_first), order == InboxOrder.Oldest) {
                            order = InboxOrder.Oldest
                        }
                    }
                }
                FilterGroup(R.string.sms_inbox_read_status) {
                    FilterChoice(stringResource(R.string.sms_inbox_read_all), read == InboxReadFilter.All) { read = InboxReadFilter.All }
                    FilterChoice(stringResource(R.string.sms_filter_unread), read == InboxReadFilter.Unread) { read = InboxReadFilter.Unread }
                    FilterChoice(stringResource(R.string.sms_inbox_read_only), read == InboxReadFilter.Read) { read = InboxReadFilter.Read }
                }
                AppPanel(color = colors.surfaceContainer) {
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
                        AppSwitchIndicator(pinnedOnly)
                    }
                }
                if (markAllRead != null) {
                    OutlinedButton(
                        onClick = { dismissThen { onAction(SmsAction.MarkAllRead) } },
                        enabled = enabled && markAllRead == MarkAllReadState.Available,
                        modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Space.compact),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                            Column(Modifier.weight(1f)) {
                                val label = if (markAllRead == MarkAllReadState.Running) {
                                    R.string.sms_mark_all_read_running
                                } else {
                                    R.string.sms_mark_all_read
                                }
                                Text(stringResource(label))
                                Text(stringResource(R.string.sms_mark_all_read_scope), style = MaterialTheme.typography.bodySmall)
                            }
                        }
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
                        order = InboxOrder.Newest
                        read = InboxReadFilter.All
                        pinnedOnly = false
                    },
                    enabled = enabled && draft != InboxFilters(),
                    modifier = Modifier.weight(1f, fill = false),
                ) {
                    Text(stringResource(R.string.sms_inbox_reset_filters))
                }
                Button(
                    onClick = {
                        dismissThen { onAction(SmsAction.ApplyInboxFilters(draft)) }
                    },
                    colors = primaryButtonColors(),
                    enabled = enabled && filtersEnabled,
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
    AppPanel(color = colors.surfaceContainer) {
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
