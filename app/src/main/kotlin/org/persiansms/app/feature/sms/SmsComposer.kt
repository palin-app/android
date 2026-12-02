package org.persiansms.app.feature.sms

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.DarkChatColors
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.Space
import org.persiansms.app.design.TonalIcon
import org.persiansms.app.design.UnicodeTextField
import org.persiansms.app.design.pressFeedback
import org.persiansms.app.design.showLoadingFeedback
import org.persiansms.app.sms.SmsSim

@Composable
internal fun Composer(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SmsIconButton(R.drawable.ic_back, R.string.sms_back, { onAction(SmsAction.Back) })
            Text(
                stringResource(R.string.sms_new_conversation),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        HorizontalDivider()
        Spacer(Modifier.weight(1f))
        if (state.access.canSend) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ComposeControls(state, onAction, editRecipient = true)
            }
        } else {
            SmsAccessPanel(state, onAction)
        }
    }
}

@Composable
internal fun ComposeControls(
    state: SmsUiState,
    onAction: (SmsAction) -> Unit,
    editRecipient: Boolean,
    sendAllowed: Boolean = true,
) {
    val draft = state.draft
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val editingMessage = !state.sending || state.canEditWhileSending
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (editRecipient) {
            val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
                if (result.resultCode == Activity.RESULT_OK) {
                    val picked = result.data?.data
                    if (picked != null) onAction(SmsAction.PickRecipient(picked)) else onAction(SmsAction.RecipientPickFailed)
                }
            }
            UnicodeTextField(
                value = draft.address,
                onValueChange = { onAction(SmsAction.EditAddress(it)) },
                modifier = Modifier.fillMaxWidth(),
                label = stringResource(R.string.sms_recipient),
                kind = InputKind.Phone,
                enabled = !state.sending,
                filled = true,
                trailingIcon = {
                    SmsIconButton(R.drawable.ic_person, R.string.sms_pick_contact, {
                        try {
                            pickContact.launch(Intent(Intent.ACTION_PICK, Phone.CONTENT_URI))
                        } catch (_: ActivityNotFoundException) {
                            onAction(SmsAction.RecipientPickFailed)
                        }
                    }, enabled = !state.sending)
                },
            )
        }
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UnicodeTextField(
                value = draft.body,
                onValueChange = { onAction(SmsAction.EditBody(it)) },
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.sms_body_label),
                maxLines = 4,
                enabled = editingMessage,
                compactMessage = true,
                trailingIcon = { insertText -> MessageEmojiPicker(editingMessage, insertText) },
            )
            val interactions = remember { MutableInteractionSource() }
            val busy = showLoadingFeedback(state.sending)
            val enabled = sendAllowed && !state.sending && draft.body.isNotBlank() && draft.address.isNotBlank()
            val label = stringResource(if (busy) R.string.sms_sending else R.string.sms_send)
            FilledIconButton(
                onClick = {
                    if (state.access.sims) onAction(SmsAction.Send) else onAction(SmsAction.RequestPermission(SmsPermission.Sim))
                },
                enabled = enabled,
                modifier = Modifier.width(Space.touch).fillMaxHeight().semantics { contentDescription = label },
                shape = MaterialTheme.shapes.medium,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (dark) DarkChatColors.composer else colors.primary,
                    contentColor = if (dark) colors.onSurface else colors.onPrimary,
                ),
                interactionSource = interactions,
            ) {
                AnimatedContent(
                    targetState = busy,
                    modifier = Modifier.size(24.dp).pressFeedback(interactions, enabled).clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                    transitionSpec = { (AppMotion.controlEnter togetherWith AppMotion.controlExit).using(null) },
                    label = "send status",
                ) { sending ->
                    if (sending) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(painterResource(R.drawable.ic_send), contentDescription = null)
                    }
                }
            }
        }
        if (!state.access.sims) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }) {
                    Text(stringResource(R.string.sms_sim_access_request))
                }
            }
        }
    }
    if (state.sendSimOptions.isNotEmpty()) SendSimDialog(state.sendSimOptions, onAction)
}

@Composable
private fun SendSimDialog(sims: List<SmsSim>, onAction: (SmsAction) -> Unit) {
    val dismiss = { onAction(SmsAction.CancelSendSim) }
    AppAlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(R.string.sms_choose_send_sim)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.tiny),
            ) {
                sims.forEach { sim ->
                    val slot = stringResource(R.string.sms_sim_slot, localizedNumber(sim.slot + 1))
                    Surface(
                        onClick = { onAction(SmsAction.SendUsingSim(sim.id)) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = Space.touch)
                                .padding(horizontal = Space.compact, vertical = Space.small),
                            horizontalArrangement = Arrangement.spacedBy(Space.compact),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TonalIcon(R.drawable.ic_sim_card)
                            Column(Modifier.weight(1f)) {
                                Text(slot, style = MaterialTheme.typography.titleMedium)
                                if (sim.name.isNotBlank() && sim.name != slot) {
                                    Text(
                                        sim.name,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                }
                            }
                            Icon(painterResource(R.drawable.ic_arrow_forward), contentDescription = null)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = dismiss) { Text(stringResource(R.string.sms_cancel_send)) }
        },
    )
}
