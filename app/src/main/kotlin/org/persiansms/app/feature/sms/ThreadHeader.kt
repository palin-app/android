package org.persiansms.app.feature.sms

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.chatPalette
import org.persiansms.app.design.Space
import org.persiansms.app.design.chevronMotion
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.smsDestination
import org.persiansms.app.sms.spamSenderKey

private data class ThreadHeaderContent(
    val read: Boolean,
    val held: Boolean,
    val contacts: Boolean,
    val contactRevision: Long,
    val senderRule: Boolean,
    val updatingSpamSender: Boolean,
    val threadPreferencesReady: Boolean,
    val incomingSim: SmsSim?,
    val threadMuted: Boolean?,
    val threadBlocked: Boolean?,
    val threadBlockUpdating: Boolean,
)

@Composable
internal fun ThreadHeader(
    thread: SmsRoute.Thread,
    contacts: SmsContacts?,
    current: State<SmsUiState>,
    searching: Boolean,
    onSearch: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val sender = remember(thread.address) { spamSenderKey(thread.address) }
    val state by remember(current, sender) {
        derivedStateOf(structuralEqualityPolicy()) {
            val value = current.value
            ThreadHeaderContent(
                value.access.read, value.access.held, value.access.contacts, value.contactRevision,
                sender != null && sender in value.spamSenders, value.updatingSpamSender, value.threadPreferencesReady,
                value.sims.firstOrNull { it.id == value.threadIncomingSubscriptionId && it.slot >= 0 },
                value.threadMuted, value.threadBlocked, value.threadBlockUpdating,
            )
        }
    }
    val contact = contactFor(thread.address, contacts, state.contacts, state.contactRevision)
    val senderRule = state.senderRule
    val senderLabel = if (senderRule) R.string.sms_spam_sender_remove else R.string.sms_spam_sender_add
    var confirmSender by rememberSaveable(thread.id) { mutableStateOf(false) }
    if (confirmSender && sender != null) {
        SpamSenderDialog(thread.address, enabling = !senderRule, onDismiss = { confirmSender = false }) {
            confirmSender = false
            onAction(SmsAction.SetSpamSender(sender, enabled = !senderRule))
        }
    }
    val titleStyle = MaterialTheme.typography.titleLarge.copy(
        fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold,
    )
    val number = remember(thread.address) { smsDestination(thread.address) }
    val incomingSim = state.incomingSim
    var expanded by rememberSaveable(thread.id) { mutableStateOf(false) }
    var confirmBlock by rememberSaveable(thread.id, number) { mutableStateOf(false) }
    LaunchedEffect(expanded, number, state.held) {
        if (expanded && number != null && state.held) onAction(SmsAction.ShowThreadDetails)
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SmsIconButton(R.drawable.ic_back, R.string.sms_back, { onAction(SmsAction.Back) })
        Box(Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch).clip(MaterialTheme.shapes.medium)
                    .clickable(
                        role = Role.Button,
                        onClickLabel = stringResource(
                            if (expanded) R.string.sms_hide_thread_details else R.string.sms_show_thread_details,
                        ),
                        onClick = { expanded = !expanded },
                    ),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmsAvatar(contact)
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(Space.tiny),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmsIdentity(
                        contact, thread.address, Modifier.weight(1f, fill = false).semantics { heading() }, style = titleStyle,
                    )
                    if (incomingSim != null) ThreadSimIcon(incomingSim.slot + 1)
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    modifier = Modifier.chevronMotion(expanded),
                )
            }
            AppDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
                    verticalArrangement = Arrangement.spacedBy(Space.tiny),
                ) {
                    SmsIdentity(contact, thread.address, Modifier.fillMaxWidth())
                    if (!contact?.name.isNullOrBlank() && thread.address.isNotBlank()) {
                        Text(
                            thread.address,
                            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (incomingSim != null) {
                        Text(
                            simLabel(incomingSim),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                if (number != null || state.threadMuted != null || state.read && sender != null) {
                    HorizontalDivider(Modifier.padding(horizontal = Space.medium, vertical = Space.tiny))
                }
                if (number != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sms_thread_call)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_call), contentDescription = null) },
                        onClick = {
                            expanded = false
                            onAction(SmsAction.DialThreadNumber(number))
                        },
                    )
                    val contactLabel = if (contact?.lookupUri == null) R.string.sms_thread_add_contact else R.string.sms_thread_view_contact
                    DropdownMenuItem(
                        text = { Text(stringResource(contactLabel)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_person), contentDescription = null) },
                        onClick = {
                            expanded = false
                            onAction(SmsAction.OpenThreadContact(number, contact?.lookupUri))
                        },
                    )
                }
                state.threadMuted?.let { muted ->
                    DropdownMenuItem(
                        text = { Text(stringResource(if (muted) R.string.sms_unmute_thread else R.string.sms_mute_thread)) },
                        leadingIcon = {
                            Icon(painterResource(if (muted) R.drawable.ic_bell else R.drawable.ic_mute), contentDescription = null)
                        },
                        onClick = {
                            expanded = false
                            onAction(SmsAction.SetThreadMuted(!muted))
                        },
                    )
                }
                if (state.read && sender != null) {
                    DropdownMenuItem(
                        text = { Text(stringResource(senderLabel)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_spam), contentDescription = null) },
                        enabled = !state.updatingSpamSender,
                        onClick = {
                            expanded = false
                            confirmSender = true
                        },
                    )
                }
                if (number != null) {
                    val blocked = state.threadBlocked
                    val label = if (blocked == true) R.string.sms_thread_unblock else R.string.sms_thread_block
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_block), contentDescription = null) },
                        enabled = blocked != null && !state.threadBlockUpdating,
                        onClick = {
                            expanded = false
                            if (blocked == true) onAction(SmsAction.SetThreadBlocked(false)) else confirmBlock = true
                        },
                    )
                }
            }
        }
        if (state.read && thread.spam) {
            SmsMenu(
                listOfNotNull(
                    SmsMenuItem(
                        if (searching) R.string.sms_close_search else R.string.sms_search,
                        R.drawable.ic_search,
                        onClick = onSearch,
                    ),
                    SmsMenuItem(R.string.sms_thread_select_messages, R.drawable.ic_select) {
                        onAction(SmsAction.StartThreadSelection)
                    },
                    if (state.threadPreferencesReady) {
                        SmsMenuItem(R.string.sms_thread_customization, R.drawable.ic_thread_appearance) {
                            onAction(SmsAction.OpenThreadCustomization)
                        }
                    } else null,
                    if (senderRule) null else SmsMenuItem(R.string.sms_not_spam, R.drawable.ic_inbox) {
                        val target = InboxTarget(thread.id, thread.address, 0)
                        onAction(SmsAction.ApplyInboxOperation(InboxOperation.NotSpam, target))
                    },
                ),
            )
        } else if (state.read) {
            ThreadOptionsButton(thread.id, current, searching, onSearch, onAction)
        }
    }
    if (confirmBlock && number != null && state.threadBlocked == false) {
        AppAlertDialog(
            onDismissRequest = { confirmBlock = false },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.sms_thread_block)) },
            text = { Text(stringResource(R.string.sms_thread_block_description)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmBlock = false
                    onAction(SmsAction.SetThreadBlocked(true))
                }) { Text(stringResource(R.string.sms_thread_block)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmBlock = false }) { Text(stringResource(R.string.sms_cancel_send)) }
            },
        )
    }
}

@Composable
private fun SpamSenderDialog(address: String, enabling: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val title = if (enabling) R.string.sms_spam_sender_add else R.string.sms_spam_sender_remove
    val note = if (enabling) R.string.sms_spam_sender_add_note else R.string.sms_spam_sender_remove_note
    AppAlertDialog(
        onDismissRequest = onDismiss,
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                Text(address, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
                Text(stringResource(note))
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(title)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sms_cancel_send)) } },
    )
}

@Composable
private fun ThreadSimIcon(slot: Int) {
    val slotLabel = localizedNumber(slot)
    val size = with(LocalDensity.current) { (11.sp.toDp() + 14.dp).coerceAtLeast(24.dp) }
    val color = chatPalette().sim
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(
            painterResource(R.drawable.ic_sim_card),
            contentDescription = stringResource(R.string.sms_thread_receiving_sim, slotLabel),
            modifier = Modifier.matchParentSize(),
            tint = color,
        )
        Text(
            slotLabel,
            modifier = Modifier.clearAndSetSemantics {},
            color = color,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
        )
    }
}
