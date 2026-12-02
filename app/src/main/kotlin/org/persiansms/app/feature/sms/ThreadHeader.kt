package org.persiansms.app.feature.sms

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.sp
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.Space
import org.persiansms.app.design.chevronMotion
import org.persiansms.app.sms.SmsContact
import org.persiansms.app.sms.smsDestination

@Composable
internal fun ThreadHeader(
    thread: SmsRoute.Thread,
    contact: SmsContact?,
    state: SmsUiState,
    searching: Boolean,
    defaultScale: Float,
    onSearch: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    if (thread.spam) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            SmsIconButton(R.drawable.ic_back, R.string.sms_back, { onAction(SmsAction.Back) })
            SmsAvatar(contact)
            SmsIdentity(contact, thread.address, Modifier.weight(1f).semantics { heading() }, large = true)
            if (state.access.read) {
                SmsMenu(
                    listOf(
                        SmsMenuItem(
                            if (searching) R.string.sms_close_search else R.string.sms_search,
                            R.drawable.ic_search,
                            onClick = onSearch,
                        ),
                        SmsMenuItem(R.string.sms_thread_select_messages, R.drawable.ic_select) {
                            onAction(SmsAction.StartThreadSelection)
                        },
                        SmsMenuItem(R.string.sms_not_spam, R.drawable.ic_inbox) {
                            val target = InboxTarget(thread.id, thread.address, 0)
                            onAction(SmsAction.ApplyInboxOperation(InboxOperation.NotSpam, target))
                        },
                    ),
                )
            }
        }
        return
    }
    val number = remember(thread.address) { smsDestination(thread.address) }
    val incomingSimSlot = state.sims.firstOrNull { it.id == state.threadIncomingSubscriptionId && it.slot >= 0 }?.slot
    var expanded by rememberSaveable(thread.id) { mutableStateOf(false) }
    var confirmBlock by rememberSaveable(thread.id, number) { mutableStateOf(false) }
    fun closeDetails() {
        expanded = false
        confirmBlock = false
    }
    BackHandler(expanded, onBack = ::closeDetails)
    LaunchedEffect(expanded, number, state.access.held) {
        if (expanded && number != null && state.access.held) onAction(SmsAction.ShowThreadDetails)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SmsIconButton(R.drawable.ic_back, R.string.sms_back, { onAction(SmsAction.Back) })
            val identity = Modifier.weight(1f).heightIn(min = 48.dp)
            Row(
                modifier = identity.clip(MaterialTheme.shapes.medium).clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(
                        if (expanded) R.string.sms_hide_thread_details else R.string.sms_show_thread_details,
                    ),
                    onClick = { if (expanded) closeDetails() else expanded = true },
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
                        contact, thread.address, Modifier.weight(1f, fill = false).semantics { heading() }, large = true,
                    )
                    if (incomingSimSlot != null) ThreadSimIcon(incomingSimSlot + 1)
                }
                Icon(
                    painter = painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    modifier = Modifier.chevronMotion(expanded),
                )
            }
            if (state.access.read) {
                ThreadOptionsButton(thread.id, state, defaultScale, searching, onSearch, onAction)
            }
        }
        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(
                animationSpec = tween(AppMotion.layoutMillis, easing = AppMotion.standard),
                expandFrom = Alignment.Top,
            ) + fadeIn(tween(AppMotion.feedbackMillis, easing = AppMotion.standard)),
            exit = shrinkVertically(
                animationSpec = tween(AppMotion.feedbackMillis, easing = AppMotion.standard),
                shrinkTowards = Alignment.Top,
            ) + fadeOut(tween(AppMotion.feedbackMillis, easing = AppMotion.standard)),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = Space.small),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    SmsIdentity(contact, thread.address, Modifier.fillMaxWidth())
                    if (!contact?.name.isNullOrBlank() && thread.address.isNotBlank()) {
                        Text(
                            thread.address,
                            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr),
                        )
                    }
                    if (incomingSimSlot != null) {
                        Text(
                            stringResource(R.string.sms_thread_receiving_sim, localizedNumber(incomingSimSlot + 1)),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    state.threadMuted?.let { muted ->
                        OutlinedButton(
                            modifier = Modifier.fillMaxWidth(),
                            enabled = expanded,
                            onClick = { onAction(SmsAction.SetThreadMuted(!muted)) },
                        ) {
                            Text(stringResource(if (muted) R.string.sms_unmute_thread else R.string.sms_mute_thread))
                        }
                    }
                    if (number == null) return@Column
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        val button = Modifier.weight(1f).fillMaxHeight()
                        val padding = PaddingValues(horizontal = Space.tiny, vertical = Space.small)
                        OutlinedButton(
                            modifier = button,
                            contentPadding = padding,
                            enabled = expanded,
                            onClick = { onAction(SmsAction.OpenThreadContact(number, contact?.lookupUri)) },
                        ) {
                            val label = if (contact?.lookupUri == null) R.string.sms_thread_add_contact else R.string.sms_thread_view_contact
                            Text(stringResource(label), textAlign = TextAlign.Center)
                        }
                        val blocked = state.threadBlocked
                        OutlinedButton(
                            modifier = button,
                            contentPadding = padding,
                            enabled = expanded && blocked != null && !state.threadBlockUpdating,
                            onClick = {
                                if (blocked == true) onAction(SmsAction.SetThreadBlocked(false)) else confirmBlock = true
                            },
                        ) {
                            val label = if (blocked == true) R.string.sms_thread_unblock else R.string.sms_thread_block
                            Text(stringResource(label), textAlign = TextAlign.Center)
                        }
                        OutlinedButton(
                            modifier = button,
                            contentPadding = padding,
                            enabled = expanded,
                            onClick = { onAction(SmsAction.DialThreadNumber(number)) },
                        ) {
                            Text(stringResource(R.string.sms_thread_call), textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }
    }
    if (expanded && confirmBlock && number != null && state.threadBlocked == false) {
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
private fun ThreadSimIcon(slot: Int) {
    val slotLabel = localizedNumber(slot)
    val size = with(LocalDensity.current) { (11.sp.toDp() + 14.dp).coerceAtLeast(24.dp) }
    val color = MaterialTheme.colorScheme.primary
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
