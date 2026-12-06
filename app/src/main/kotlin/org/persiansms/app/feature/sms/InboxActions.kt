package org.persiansms.app.feature.sms

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.semantics
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.SelectionToolbarSurface
import org.persiansms.app.design.Space
import org.persiansms.app.design.lightFloatingShadow
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.smsDestination
import org.persiansms.app.feature.sms.inbox.InboxControlsState

@Composable
internal fun simLabel(sim: SmsSim): String {
    val slot = localizedNumber(sim.slot + 1)
    return if (sim.name.isBlank()) stringResource(R.string.sms_sim_slot, slot)
    else stringResource(R.string.sms_sim_slot_carrier, slot, sim.name)
}

@Composable
internal fun InboxConversationMenu(
    conversation: SmsConversation,
    spam: Boolean,
    expanded: Boolean,
    onDismiss: () -> Unit,
    onAction: (SmsAction) -> Unit,
    actionsEnabled: Boolean,
    hasRole: Boolean,
    muted: Boolean = false,
    blocked: Boolean? = null,
    folder: String? = null,
) {
    AppDropdownMenu(expanded, onDismissRequest = onDismiss) {
        val target = conversation.inboxTarget()
        val apply: (InboxOperation) -> Unit = {
            onDismiss()
            onAction(SmsAction.ApplyInboxOperation(it, target))
        }
        if (folder != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.sms_folder_remove_conversation)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_close), contentDescription = null) },
                enabled = actionsEnabled,
                onClick = {
                    onDismiss()
                    onAction(SmsAction.RemoveThreadFromFolder(folder, target.threadId))
                },
            )
        }
        if (!spam) {
            InboxOperationItem(if (conversation.unread > 0) InboxOperation.Read else InboxOperation.Unread, actionsEnabled, hasRole, apply)
            InboxOperationItem(if (conversation.pinned) InboxOperation.Unpin else InboxOperation.Pin, actionsEnabled, hasRole, apply)
            InboxOperationItem(if (muted) InboxOperation.Unmute else InboxOperation.Mute, actionsEnabled, hasRole, apply)
        }
        InboxOperationItem(if (spam) InboxOperation.NotSpam else InboxOperation.MoveToSpam, actionsEnabled, hasRole, apply)
        if (!spam) {
            InboxOperationItem(
                if (blocked == true) InboxOperation.Unblock else InboxOperation.Block,
                actionsEnabled && blocked != null, hasRole, apply,
            )
        }
        DropdownMenuItem(
            text = { Text(stringResource(R.string.sms_inbox_select)) },
            leadingIcon = { Icon(painterResource(R.drawable.ic_select), contentDescription = null) },
            enabled = actionsEnabled,
            onClick = {
                onDismiss()
                onAction(SmsAction.SelectInboxThread(target))
            },
        )
        if (!spam) {
            HorizontalDivider()
            InboxOperationItem(InboxOperation.Delete, actionsEnabled, hasRole, apply)
        }
    }
}

@Composable
internal fun InboxSelectionToolbar(state: InboxControlsState, spam: Boolean, floating: Boolean, onAction: (SmsAction) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val count = state.inboxSelection.size
    val ids = state.inboxSelection.keys
    val colors = MaterialTheme.colorScheme
    val apply: (InboxOperation) -> Unit = {
        expanded = false
        onAction(SmsAction.ApplyInboxOperation(it))
    }

    val shadowPadding = if (LocalAppDarkTheme.current) Modifier else {
        Modifier.padding(start = Space.tiny, top = Space.tiny, end = Space.tiny)
    }
    Box(Modifier.fillMaxWidth().background(colors.background).padding(bottom = Space.small).then(shadowPadding)) {
        val shadow = if (floating) Modifier.lightFloatingShadow(MaterialTheme.shapes.medium) else Modifier
        SelectionToolbarSurface(shadow) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SmsIconButton(R.drawable.ic_close, R.string.sms_inbox_clear_selection, { onAction(SmsAction.ClearInboxSelection) })
                Text(
                    pluralStringResource(R.plurals.sms_inbox_selected, count, localizedNumber(count)),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                SmsIconButton(
                    if (spam) R.drawable.ic_inbox else R.drawable.ic_spam,
                    if (spam) R.string.sms_restore_selected else R.string.sms_move_selected_to_spam,
                    { apply(if (spam) InboxOperation.NotSpam else InboxOperation.MoveToSpam) },
                    !state.inboxActionRunning,
                )
                if (!spam) {
                    SmsIconButton(
                        R.drawable.ic_delete, R.string.sms_inbox_delete, { apply(InboxOperation.Delete) },
                        state.hasRole && !state.inboxActionRunning,
                    )
                    Box {
                        SmsIconButton(R.drawable.ic_more, R.string.sms_more_options, { expanded = true }, !state.inboxActionRunning)
                        if (!expanded || inboxOverlayActive { expanded = false }) AppDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                            val actionsEnabled = !state.inboxActionRunning
                            val hasRole = state.hasRole
                            InboxOperationItem(InboxOperation.Read, actionsEnabled, hasRole, apply)
                            InboxOperationItem(InboxOperation.Unread, actionsEnabled, hasRole, apply)
                            val pinned = state.pinned
                            val muted = state.muted
                            InboxOperationItem(if (pinned.containsAll(ids)) InboxOperation.Unpin else InboxOperation.Pin, actionsEnabled, hasRole, apply)
                            InboxOperationItem(if (muted.containsAll(ids)) InboxOperation.Unmute else InboxOperation.Mute, actionsEnabled, hasRole, apply)
                            val canBlock = state.inboxSelection.values.all { smsDestination(it.address) != null }
                            InboxOperationItem(InboxOperation.Block, actionsEnabled && canBlock, hasRole, apply)
                            InboxOperationItem(InboxOperation.Unblock, actionsEnabled && canBlock, hasRole, apply)
                        }
                    }
                }
            }
        }
        InlineLoadingProgress(state.inboxActionRunning, Modifier.align(Alignment.BottomCenter).padding(horizontal = Space.small))
    }
}

@Composable
private fun InboxOperationItem(
    operation: InboxOperation,
    enabled: Boolean,
    hasRole: Boolean,
    apply: (InboxOperation) -> Unit,
) {
    val (label, icon) = when (operation) {
        InboxOperation.Read -> R.string.sms_notification_mark_read to R.drawable.ic_read
        InboxOperation.Unread -> R.string.sms_inbox_mark_unread to R.drawable.ic_unread
        InboxOperation.Pin -> R.string.sms_inbox_pin to R.drawable.ic_pin
        InboxOperation.Unpin -> R.string.sms_inbox_unpin to R.drawable.ic_pin
        InboxOperation.Mute -> R.string.sms_mute_thread to R.drawable.ic_mute
        InboxOperation.Unmute -> R.string.sms_unmute_thread to R.drawable.ic_bell
        InboxOperation.MoveToSpam -> R.string.sms_move_conversation_to_spam to R.drawable.ic_spam
        InboxOperation.NotSpam -> R.string.sms_not_spam to R.drawable.ic_inbox
        InboxOperation.Block -> R.string.sms_thread_block to R.drawable.ic_block
        InboxOperation.Unblock -> R.string.sms_thread_unblock to R.drawable.ic_block
        InboxOperation.Delete -> R.string.sms_inbox_delete to R.drawable.ic_delete
    }
    DropdownMenuItem(
        text = { Text(stringResource(label)) },
        leadingIcon = { Icon(painterResource(icon), contentDescription = null) },
        enabled = enabled && (!operation.requiresRole || hasRole),
        onClick = { apply(operation) },
    )
}

@Composable
internal fun InboxDeleteDialog(count: Int, onAction: (SmsAction) -> Unit) {
    AppAlertDialog(
        onDismissRequest = { onAction(SmsAction.DismissInboxDelete) },
        properties = ExplicitDismissDialogProperties,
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
