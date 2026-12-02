package org.persiansms.app.feature.sms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import org.persiansms.app.R
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.Space

@Composable
internal fun SpamHistoryDialog(
    scanUpdates: Flow<SmsScan?>,
    restoring: Boolean,
    restoredCount: Int?,
    onDismiss: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val scan = scanUpdates.collectAsStateWithLifecycle(initialValue = null).value
    val running = scan?.status == ScanStatus.RUNNING
    val control = when (scan?.status) {
        ScanStatus.RUNNING -> R.string.sms_scan_pause
        ScanStatus.PAUSED, ScanStatus.FAILED -> R.string.sms_scan_resume
        else -> R.string.sms_scan_apply
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(R.string.sms_scan_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Text(stringResource(R.string.sms_scan_description))
                if (scan != null) {
                    val status = when (scan.status) {
                        ScanStatus.RUNNING -> R.string.sms_scan_running
                        ScanStatus.PAUSED, ScanStatus.CANCELLED -> R.string.sms_scan_paused
                        ScanStatus.COMPLETE -> R.string.sms_scan_complete
                        ScanStatus.FAILED -> R.string.sms_scan_failed
                    }
                    Text(stringResource(status))
                    Text(pluralStringResource(R.plurals.sms_scan_checked, scan.processed, localizedNumber(scan.processed)))
                }
                if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
                HorizontalDivider()
                Text(stringResource(R.string.sms_restore_notices_description))
                OutlinedButton(
                    onClick = { onAction(SmsAction.RestoreSpamNotices) },
                    enabled = !running && !restoring,
                ) {
                    Text(stringResource(R.string.sms_restore_notices))
                }
                if (restoring) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (restoredCount != null) {
                    Text(pluralStringResource(R.plurals.sms_restored_notices, restoredCount, localizedNumber(restoredCount)))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onAction(if (running) SmsAction.PauseSpamHistory else SmsAction.ScanSpamHistory) },
                enabled = !restoring,
            ) {
                Text(stringResource(control))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sms_scan_close)) } },
    )
}
