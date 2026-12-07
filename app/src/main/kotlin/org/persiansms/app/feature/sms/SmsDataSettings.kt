package org.persiansms.app.feature.sms

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.DestinationRow
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space
import org.persiansms.app.sms.spamSenderKey
import org.persiansms.app.sms.isBackupPasswordCharacter
import org.persiansms.app.sms.SmsBackupMode
import org.persiansms.app.sms.TrainingBackupSummary
import java.text.NumberFormat

@Composable
internal fun SmsBackupSettings(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val enabled = state.access.read && !state.backupBusy
    val colors = MaterialTheme.colorScheme
    var confirmImport by rememberSaveable { mutableStateOf(false) }
    var confirmTraining by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        AppPanel(color = colors.surfaceContainer) {
            DestinationRow(R.string.sms_backup_all, null, R.drawable.ic_copy, enabled) {
                onAction(SmsAction.PickBackupDestination(SmsBackupMode.All))
            }
            AppPanelDivider()
            DestinationRow(R.string.sms_backup_spam, null, R.drawable.ic_spam, enabled) {
                onAction(SmsAction.PickBackupDestination(SmsBackupMode.Spam))
            }
            AppPanelDivider()
            DestinationRow(R.string.sms_backup_training, R.string.sms_backup_training_note, R.drawable.ic_filter, enabled) {
                confirmTraining = true
            }
            AppPanelDivider()
            DestinationRow(R.string.sms_palay_export, null, R.drawable.ic_filter, enabled) {
                onAction(SmsAction.PalayExport.Open)
            }
        }
        AppPanel {
            DestinationRow(R.string.sms_backup_import, R.string.sms_backup_import_note, R.drawable.ic_inbox, enabled && state.access.held) {
                confirmImport = true
            }
        }
        Text(
            stringResource(R.string.sms_backup_export_note),
            modifier = Modifier.padding(horizontal = Space.small),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        if (state.backupBusy) {
            AppPanel(color = colors.secondaryContainer) {
                Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    val progress = state.backupProgress
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        Text(
                            stringResource(if (state.backupStopping) R.string.sms_backup_stopping else R.string.sms_backup_working),
                            Modifier.weight(1f),
                            color = colors.onSecondaryContainer,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (progress != null) {
                            val locale = LocalAppLocale.current
                            val percent = remember(progress, locale) { NumberFormat.getPercentInstance(locale).format(progress / 100.0) }
                            Text(percent, color = colors.onSecondaryContainer, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                    if (progress == null) InlineLoadingProgress(loading = true)
                    else LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
                    TextButton(
                        onClick = { onAction(SmsAction.CancelBackup) },
                        enabled = !state.backupStopping,
                        modifier = Modifier.align(Alignment.End),
                    ) { Text(stringResource(R.string.sms_backup_stop)) }
                }
            }
        }
        if (state.backupCancelled) {
            Text(
                stringResource(R.string.sms_backup_cancelled),
                Modifier.padding(horizontal = Space.small).semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        state.backupResult?.takeUnless { it.passwordRejected }?.let { result ->
            AppPanel(color = if (result.failed) colors.errorContainer else colors.secondaryContainer) {
                val training = result.training
                if (training != null) {
                    TrainingBackupResult(result.messages, training)
                    return@AppPanel
                }
                val count = localizedNumber(result.messages)
                val duplicates = localizedNumber(result.duplicates)
                val feedback = when {
                    result.importing && result.failed -> stringResource(R.string.sms_backup_import_error, count)
                    result.importing -> stringResource(R.string.sms_backup_import_complete, count, duplicates)
                    result.trainingContactsUnavailable -> stringResource(R.string.sms_backup_training_contacts_error)
                    result.failed -> stringResource(R.string.sms_backup_export_error)
                    else -> stringResource(R.string.sms_backup_export_complete, count)
                }
                Text(
                    feedback, Modifier.padding(Space.medium).semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (result.failed) colors.onErrorContainer else colors.onSecondaryContainer,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
    if (confirmTraining) {
        val hasContacts = state.access.contacts
        AppAlertDialog(
            onDismissRequest = { confirmTraining = false },
            title = { Text(stringResource(R.string.sms_backup_training)) },
            text = {
                Text(stringResource(if (hasContacts) R.string.sms_backup_training_warning else R.string.sms_backup_training_contacts_required))
            },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    if (hasContacts) {
                        confirmTraining = false
                        onAction(SmsAction.PickBackupDestination(SmsBackupMode.Training))
                    } else onAction(SmsAction.RequestPermission(SmsPermission.Contacts))
                }) {
                    Text(stringResource(if (hasContacts) R.string.sms_backup_choose_file else R.string.sms_contacts_permission))
                }
            },
            dismissButton = { TextButton(onClick = { confirmTraining = false }) { Text(stringResource(R.string.sms_cancel_send)) } },
        )
    }
    if (confirmImport) {
        AppAlertDialog(
            onDismissRequest = { confirmImport = false },
            title = { Text(stringResource(R.string.sms_backup_import)) },
            text = { Text(stringResource(R.string.sms_backup_import_confirm)) },
            confirmButton = {
                TextButton(enabled = enabled && state.access.held, onClick = {
                    confirmImport = false
                    onAction(SmsAction.PickBackupSource)
                }) { Text(stringResource(R.string.sms_backup_choose_file)) }
            },
            dismissButton = { TextButton(onClick = { confirmImport = false }) { Text(stringResource(R.string.sms_cancel_send)) } },
        )
    }
    val request = state.backupRequest
    if (request != null && !state.backupBusy) {
        BackupPasswordDialog(request.importing, state.backupResult?.passwordRejected == true, onAction)
    }
}

@Composable
private fun TrainingBackupResult(retained: Int, result: TrainingBackupSummary) {
    val locale = LocalAppLocale.current
    val reduction = if (result.scanned == 0) 0.0 else (result.scanned - retained).toDouble() / result.scanned
    val percentage = remember(locale, reduction) {
        NumberFormat.getPercentInstance(locale).apply { maximumFractionDigits = 1 }.format(reduction)
    }
    val bytes = Formatter.formatFileSize(LocalContext.current, result.bytes)
    val summary = stringResource(
        R.string.sms_backup_training_summary,
        localizedNumber(result.scanned), localizedNumber(result.nonIncoming), localizedNumber(result.savedContacts),
        localizedNumber(result.twoWayMessages), localizedNumber(result.twoWayNumbers), localizedNumber(retained),
        localizedNumber(retained - result.archived), localizedNumber(result.archived), percentage, bytes,
    )
    Column(Modifier.padding(Space.medium).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Text(stringResource(R.string.sms_backup_training_complete), style = MaterialTheme.typography.titleMedium)
        Text(summary, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun BackupPasswordDialog(importing: Boolean, rejected: Boolean, onAction: (SmsAction) -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val mismatch = !importing && confirmation.isNotEmpty() && password != confirmation
    val dismiss = { onAction(SmsAction.DismissBackupPassword) }
    AppAlertDialog(
        onDismissRequest = dismiss,
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(if (importing) R.string.sms_backup_unlock else R.string.sms_backup_encrypt)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                Text(stringResource(if (importing) R.string.sms_backup_unlock_note else R.string.sms_backup_encrypt_note))
                OutlinedTextField(
                    value = password, onValueChange = { input ->
                        if (input.length <= 128 && (importing || input.all(::isBackupPasswordCharacter))) password = input
                    },
                    label = { Text(stringResource(R.string.sms_backup_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = if (importing) KeyboardType.Password else KeyboardType.Ascii),
                    isError = rejected, singleLine = true,
                )
                if (!importing) {
                    OutlinedTextField(
                        value = confirmation, onValueChange = { input ->
                            if (input.length <= 128 && input.all(::isBackupPasswordCharacter)) confirmation = input
                        },
                        label = { Text(stringResource(R.string.sms_backup_password_repeat)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        isError = mismatch, singleLine = true,
                    )
                }
                if (rejected || mismatch) {
                    Text(
                        stringResource(if (rejected) R.string.sms_backup_password_rejected else R.string.sms_backup_password_mismatch),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = password.isNotBlank() && (importing || password == confirmation),
                onClick = {
                    onAction(SmsAction.SubmitBackupPassword(password.toCharArray()))
                    password = ""
                    confirmation = ""
                },
            ) { Text(stringResource(if (importing) R.string.sms_backup_import else R.string.sms_backup_encrypt)) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.sms_cancel_send)) } },
    )
}

@Composable
internal fun SpamSenderSettings(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val enabled = state.access.read && !state.updatingSpamSender
    var adding by rememberSaveable { mutableStateOf(false) }
    var address by rememberSaveable { mutableStateOf("") }
    var removing by rememberSaveable { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        AppPanel {
            DestinationRow(R.string.sms_spam_sender_new, R.string.sms_spam_sender_settings_note, R.drawable.ic_spam, enabled) {
                address = ""
                adding = true
            }
            state.spamSenders.forEach { sender ->
                AppPanelDivider()
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.tiny),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        sender, Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                    )
                    TextButton(onClick = { removing = sender }, enabled = enabled) {
                        Text(stringResource(R.string.sms_spam_sender_remove))
                    }
                }
            }
            if (state.updatingSpamSender) InlineLoadingProgress(loading = true, Modifier.padding(horizontal = Space.medium))
        }
    }
    if (adding) {
        val sender = spamSenderKey(address)
        AppAlertDialog(
            onDismissRequest = { adding = false },
            title = { Text(stringResource(R.string.sms_spam_sender_new)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.medium)) {
                    Text(stringResource(R.string.sms_spam_sender_add_note))
                    OutlinedTextField(
                        value = address, onValueChange = { address = it.take(128) },
                        label = { Text(stringResource(R.string.sms_spam_sender_address)) },
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = enabled && sender != null && sender !in state.spamSenders, onClick = {
                    adding = false
                    sender?.let { onAction(SmsAction.SetSpamSender(it, enabled = true)) }
                }) { Text(stringResource(R.string.sms_spam_sender_add)) }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text(stringResource(R.string.sms_cancel_send)) } },
        )
    }
    removing?.let { sender ->
        SpamSenderDialog(sender, enabling = false, onDismiss = { removing = null }) {
            removing = null
            onAction(SmsAction.SetSpamSender(sender, enabled = false))
        }
    }
}

@Composable
internal fun SpamSenderDialog(address: String, enabling: Boolean, onDismiss: () -> Unit, onConfirm: () -> Unit) {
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
