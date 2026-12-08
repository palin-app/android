package org.persiansms.app.feature.sms

import androidx.annotation.StringRes
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextAlign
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
import org.persiansms.app.sms.SmsSim

internal enum class MarkAllReadState { Available, Running, Unavailable }

@Composable
internal fun InboxFilterMenu(
    filters: InboxFilters,
    filtersEnabled: Boolean,
    onAction: (SmsAction) -> Unit,
    sims: List<SmsSim>,
    markAllRead: MarkAllReadState? = null,
    showOrder: Boolean = true,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val count = (if (filters.sim != null) 1 else 0) + (if (showOrder && filters.order != InboxOrder.Newest) 1 else 0) +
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
        InboxFilterSheet(filters, sims, filtersEnabled, markAllRead, showOrder, { expanded = false }, onAction)
    }
}

@Composable
private fun InboxFilterSheet(
    applied: InboxFilters,
    sims: List<SmsSim>,
    filtersEnabled: Boolean,
    markAllRead: MarkAllReadState?,
    showOrder: Boolean,
    onDismiss: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    var order by rememberSaveable { mutableStateOf(applied.order) }
    var read by rememberSaveable { mutableStateOf(applied.read) }
    var pinnedOnly by rememberSaveable { mutableStateOf(applied.pinnedOnly) }
    var sim by rememberSaveable { mutableStateOf(applied.sim) }
    val slots = remember(sims) { sims.filter { it.slot >= 0 }.distinctBy { it.id }.sortedBy { it.slot } }
    val draft = InboxFilters(sim = sim?.takeIf { id -> slots.any { it.id == id } }, order = order, read = read, pinnedOnly = pinnedOnly)
    val defaults = InboxFilters(order = if (showOrder) InboxOrder.Newest else applied.order)
    val colors = MaterialTheme.colorScheme

    SlidingSheet(onDismiss, maxWidth = 480.dp, showDragHandle = true) { enabled, dismissThen ->
        SheetHeader(R.string.sms_inbox_filters, onClose = { dismissThen {} }, enabled = enabled)
        Column(Modifier.fillMaxWidth().padding(horizontal = Space.medium).padding(bottom = Space.medium)) {
            Column(
                Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (slots.isNotEmpty()) {
                    FilterGroup(R.string.sms_sim_access_title, R.drawable.ic_sim_card) {
                        FilterChoice(stringResource(R.string.sms_filter_all_sims), draft.sim == null, enabled) { sim = null }
                        for (slot in slots) {
                            FilterChoice(simLabel(slot), draft.sim == slot.id, enabled) { sim = slot.id }
                        }
                    }
                }
                if (showOrder) {
                    FilterGroup(R.string.sms_inbox_sort_order, R.drawable.ic_filter) {
                        FilterChoice(stringResource(R.string.sms_inbox_newest_first), order == InboxOrder.Newest, enabled) {
                            order = InboxOrder.Newest
                        }
                        FilterChoice(stringResource(R.string.sms_inbox_oldest_first), order == InboxOrder.Oldest, enabled) {
                            order = InboxOrder.Oldest
                        }
                    }
                }
                FilterGroup(R.string.sms_inbox_read_status, R.drawable.ic_read) {
                    FilterChoice(stringResource(R.string.sms_inbox_read_all), read == InboxReadFilter.All, enabled) { read = InboxReadFilter.All }
                    FilterChoice(stringResource(R.string.sms_filter_unread), read == InboxReadFilter.Unread, enabled) { read = InboxReadFilter.Unread }
                    FilterChoice(stringResource(R.string.sms_inbox_read_only), read == InboxReadFilter.Read, enabled) { read = InboxReadFilter.Read }
                }
                AppPanel(color = colors.surfaceContainer) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = Space.touch).toggleable(
                            value = pinnedOnly, enabled = enabled, role = Role.Switch, onValueChange = { pinnedOnly = it },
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
                        order = defaults.order
                        read = InboxReadFilter.All
                        pinnedOnly = false
                        sim = null
                    },
                    enabled = enabled && draft != defaults,
                    modifier = Modifier.weight(1f).heightIn(min = Space.touch),
                ) {
                    Text(stringResource(R.string.sms_inbox_reset_filters))
                }
                Button(
                    onClick = {
                        dismissThen { onAction(SmsAction.ApplyInboxFilters(draft)) }
                    },
                    colors = primaryButtonColors(),
                    enabled = enabled && filtersEnabled && draft != applied,
                    modifier = Modifier.weight(1f).heightIn(min = Space.touch),
                ) {
                    Text(stringResource(R.string.sms_thread_apply))
                }
            }
        }
    }
}

@Composable
private fun FilterGroup(@StringRes title: Int, @DrawableRes icon: Int, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    AppPanel(color = colors.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(Space.compact), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(icon), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                Text(stringResource(title), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
            }
            FlowRow(
                Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalArrangement = Arrangement.spacedBy(Space.tiny),
            ) { content() }
        }
    }
}

@Composable
private fun FilterChoice(label: String, checked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    Surface(
        shape = shape,
        color = if (checked) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (checked) colors.onPrimaryContainer else colors.onSurfaceVariant,
    ) {
        Row(
            Modifier.heightIn(min = Space.touch)
                .selectable(selected = checked, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = Space.compact, vertical = Space.tiny),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (checked) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
        }
    }
}
