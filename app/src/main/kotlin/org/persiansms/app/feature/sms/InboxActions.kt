package org.persiansms.app.feature.sms

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import org.persiansms.app.R
import org.persiansms.app.design.Space
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.smsDestination

@Composable
internal fun InboxFilterMenu(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val active = state.sims.firstOrNull { it.id == state.inboxSim }
    val colors = MaterialTheme.colorScheme
    val label = when {
        active != null -> stringResource(R.string.sms_sim_filter_active, simLabel(active))
        state.activeCategory != null -> stringResource(R.string.sms_thread_category_filter_active, state.activeCategory.orEmpty())
        state.unreadOnly -> stringResource(R.string.sms_unread_filter_active)
        else -> stringResource(R.string.sms_inbox_filters)
    }
    Box {
        IconButton(
            onClick = { expanded = true },
            colors = if (active != null || state.unreadOnly || state.activeCategory != null) {
                IconButtonDefaults.iconButtonColors(
                    containerColor = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                )
            } else IconButtonDefaults.iconButtonColors(),
        ) {
            Icon(painterResource(R.drawable.ic_filter), contentDescription = label)
        }
        DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
            fun select(id: Int?) {
                expanded = false
                onAction(SmsAction.SetInboxSim(id))
            }
            SimFilterOption(stringResource(R.string.sms_filter_all_sims), active == null) { select(null) }
            state.sims.forEach { sim ->
                SimFilterOption(simLabel(sim), active?.id == sim.id) { select(sim.id) }
            }
            if (state.access.available && !state.access.sims) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sms_sim_access_request)) },
                    onClick = {
                        expanded = false
                        onAction(SmsAction.RequestPermission(SmsPermission.Sim))
                    },
                )
            }
            val categories = state.inboxPreferences?.categories.orEmpty().values.distinct()
            if (categories.isNotEmpty()) {
                HorizontalDivider()
                (listOf(null) + categories).forEach { category ->
                    val checked = category == state.activeCategory
                    DropdownMenuItem(
                        text = { Text(category ?: stringResource(R.string.sms_thread_all_categories)) },
                        leadingIcon = {
                            Icon(
                                painterResource(if (checked) R.drawable.ic_check else R.drawable.ic_thread_category),
                                contentDescription = null,
                            )
                        },
                        modifier = Modifier.semantics { selected = checked },
                        onClick = {
                            onAction(SmsAction.FilterInboxCategory(category))
                            expanded = false
                        },
                    )
                }
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sms_filter_unread)) },
                onClick = {
                    expanded = false
                    onAction(SmsAction.SetInboxUnreadOnly(!state.unreadOnly))
                },
                leadingIcon = { Checkbox(checked = state.unreadOnly, onCheckedChange = null) },
                modifier = Modifier.semantics { selected = state.unreadOnly },
            )
        }
    }
}

@Composable
internal fun simLabel(sim: SmsSim): String {
    val slot = localizedNumber(sim.slot + 1)
    return if (sim.name.isBlank()) stringResource(R.string.sms_sim_slot, slot)
    else stringResource(R.string.sms_sim_slot_carrier, slot, sim.name)
}

@Composable
private fun SimFilterOption(label: String, checked: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        leadingIcon = {
            Icon(painterResource(if (checked) R.drawable.ic_check else R.drawable.ic_sim_card), contentDescription = null)
        },
        modifier = Modifier.semantics { selected = checked },
    )
}

@Composable
internal fun InboxConversationMenu(
    conversation: SmsConversation,
    state: SmsUiState,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val target = conversation.inboxTarget()
    val muted = target.threadId in state.inboxPreferences?.muted.orEmpty()
    val blocked = state.inboxBlocked?.takeIf { it.first == target.threadId }?.second
    DropdownMenu(expanded, onDismissRequest = onDismiss) {
        val apply: (InboxOperation) -> Unit = {
            onDismiss()
            onAction(SmsAction.ApplyInboxOperation(it, target))
        }
        InboxOperationItem(if (conversation.unread > 0) InboxOperation.Read else InboxOperation.Unread, state, apply)
        InboxOperationItem(if (conversation.pinned) InboxOperation.Unpin else InboxOperation.Pin, state, apply)
        InboxOperationItem(if (muted) InboxOperation.Unmute else InboxOperation.Mute, state, apply)
        InboxOperationItem(InboxOperation.Archive, state, apply)
        InboxOperationItem(
            if (blocked == true) InboxOperation.Unblock else InboxOperation.Block,
            state, apply, enabled = blocked != null,
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.sms_inbox_select)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_select), contentDescription = null) },
            enabled = !state.inboxActionRunning,
            onClick = {
                onDismiss()
                onAction(SmsAction.SelectInboxThread(target))
            },
        )
        HorizontalDivider()
        InboxOperationItem(InboxOperation.Delete, state, apply)
    }
}

@Composable
internal fun InboxSelectionToolbar(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val count = state.inboxSelection.size
    val ids = state.inboxSelection.keys
    val colors = MaterialTheme.colorScheme
    val apply: (InboxOperation) -> Unit = {
        expanded = false
        onAction(SmsAction.ApplyInboxOperation(it))
    }

    Box(Modifier.fillMaxWidth().background(colors.background).padding(bottom = Space.small)) {
        Surface(shape = MaterialTheme.shapes.medium, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SmsIconButton(R.drawable.ic_close, R.string.sms_inbox_clear_selection, { onAction(SmsAction.ClearInboxSelection) })
                Text(
                    pluralStringResource(R.plurals.sms_inbox_selected, count, localizedNumber(count)),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                SmsIconButton(R.drawable.ic_archive, R.string.sms_inbox_archive, { apply(InboxOperation.Archive) }, !state.inboxActionRunning)
                SmsIconButton(
                    R.drawable.ic_delete, R.string.sms_inbox_delete, { apply(InboxOperation.Delete) },
                    state.access.held && !state.inboxActionRunning,
                )
                Box {
                    SmsIconButton(R.drawable.ic_more, R.string.sms_more_options, { expanded = true }, !state.inboxActionRunning)
                    DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                        InboxOperationItem(InboxOperation.Read, state, apply)
                        InboxOperationItem(InboxOperation.Unread, state, apply)
                        val pinned = state.inboxPreferences?.pinned.orEmpty()
                        val muted = state.inboxPreferences?.muted.orEmpty()
                        InboxOperationItem(if (pinned.containsAll(ids)) InboxOperation.Unpin else InboxOperation.Pin, state, apply)
                        InboxOperationItem(if (muted.containsAll(ids)) InboxOperation.Unmute else InboxOperation.Mute, state, apply)
                        val canBlock = state.inboxSelection.values.all { smsDestination(it.address) != null }
                        InboxOperationItem(InboxOperation.Block, state, apply, canBlock)
                        InboxOperationItem(InboxOperation.Unblock, state, apply, canBlock)
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxOperationItem(
    operation: InboxOperation,
    state: SmsUiState,
    apply: (InboxOperation) -> Unit,
    enabled: Boolean = true,
) {
    val (label, icon) = when (operation) {
        InboxOperation.Read -> R.string.sms_notification_mark_read to R.drawable.ic_read
        InboxOperation.Unread -> R.string.sms_inbox_mark_unread to R.drawable.ic_unread
        InboxOperation.Pin -> R.string.sms_inbox_pin to R.drawable.ic_pin
        InboxOperation.Unpin -> R.string.sms_inbox_unpin to R.drawable.ic_pin
        InboxOperation.Mute -> R.string.sms_mute_thread to R.drawable.ic_mute
        InboxOperation.Unmute -> R.string.sms_unmute_thread to R.drawable.ic_bell
        InboxOperation.Archive -> R.string.sms_inbox_archive to R.drawable.ic_archive
        InboxOperation.Block -> R.string.sms_thread_block to R.drawable.ic_block
        InboxOperation.Unblock -> R.string.sms_thread_unblock to R.drawable.ic_block
        InboxOperation.Delete -> R.string.sms_inbox_delete to R.drawable.ic_delete
    }
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        enabled = enabled && !state.inboxActionRunning && (!operation.requiresRole || state.access.held),
        onClick = { apply(operation) },
    )
}

@Composable
internal fun InboxDeleteDialog(count: Int, onAction: (SmsAction) -> Unit) {
    AlertDialog(
        onDismissRequest = { onAction(SmsAction.DismissInboxDelete) },
        title = { Text(stringResource(R.string.sms_inbox_delete)) },
        text = { Text(pluralStringResource(R.plurals.sms_inbox_delete_confirm, count, localizedNumber(count))) },
        confirmButton = {
            TextButton(onClick = { onAction(SmsAction.ConfirmInboxDelete) }) {
                Text(stringResource(R.string.sms_inbox_delete_confirm_button), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = { onAction(SmsAction.DismissInboxDelete) }) {
                Text(stringResource(R.string.sms_cancel_send))
            }
        },
    )
}
