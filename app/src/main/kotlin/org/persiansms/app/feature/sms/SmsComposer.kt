package org.persiansms.app.feature.sms

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.Space
import org.persiansms.app.design.UnicodeTextField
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
internal fun ComposeControls(state: SmsUiState, onAction: (SmsAction) -> Unit, editRecipient: Boolean) {
    val draft = state.draft
    val colors = MaterialTheme.colorScheme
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
        // Re-enable this image picker and its MMS attachment button only when the user asks.
        // val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        //     if (uri != null) onAction(SmsAction.PickMmsImage(uri))
        // }
        if (draft.image != null) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Icon(painterResource(R.drawable.ic_attach_image), contentDescription = null)
                Text(stringResource(R.string.mms_image_attached), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                SmsIconButton(R.drawable.ic_close, R.string.mms_remove_image, { onAction(SmsAction.RemoveMmsImage) }, !state.sending)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Re-enable only when the user asks to show the MMS attachment button again.
            // SmsIconButton(
            //     R.drawable.ic_attach_image, R.string.mms_attach_image,
            //     {
            //         try {
            //             pickImage.launch("image/*")
            //         } catch (_: ActivityNotFoundException) {
            //             onAction(SmsAction.ThreadSettingsUnavailable)
            //         }
            //     },
            //     enabled = !state.sending && !state.preparingMms,
            // )
            UnicodeTextField(
                value = draft.body,
                onValueChange = { onAction(SmsAction.EditBody(it)) },
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.sms_body_label),
                maxLines = 4,
                enabled = editingMessage,
                filled = true,
                trailingIcon = { insertText -> MessageEmojiPicker(editingMessage, insertText) },
            )
            FilledIconButton(
                onClick = {
                    if (state.access.sims) onAction(SmsAction.Send) else onAction(SmsAction.RequestPermission(SmsPermission.Sim))
                },
                enabled = !state.sending && !state.preparingMms &&
                    (draft.body.isNotBlank() || draft.image != null) && draft.address.isNotBlank(),
                modifier = Modifier.size(56.dp),
                shape = MaterialTheme.shapes.medium,
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = colors.primary),
            ) {
                if (state.sending && draft.image == null) {
                    val sending = stringResource(R.string.sms_sending)
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp).semantics { contentDescription = sending },
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(painterResource(R.drawable.ic_send), stringResource(R.string.sms_send))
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
    AlertDialog(
        onDismissRequest = dismiss,
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(R.string.sms_choose_send_sim)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                sims.forEach { sim ->
                    val slot = stringResource(R.string.sms_sim_slot, localizedNumber(sim.slot + 1))
                    Surface(
                        onClick = { onAction(SmsAction.SendUsingSim(sim.id)) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Column(Modifier.padding(Space.compact)) {
                            Text(slot, style = MaterialTheme.typography.titleMedium)
                            if (sim.name.isNotBlank() && sim.name != slot) {
                                Text(sim.name, style = MaterialTheme.typography.bodyMedium)
                            }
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
