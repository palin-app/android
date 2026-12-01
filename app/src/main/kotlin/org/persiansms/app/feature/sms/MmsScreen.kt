package org.persiansms.app.feature.sms

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.ScreenLoading
import org.persiansms.app.design.Space

@Composable
internal fun MediaList(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    ScreenLoading(state.media.any { it.state == "downloading" }, label = R.string.mms_downloading)
    ScreenLoading(state.media.any { it.state == "sending" }, label = R.string.mms_sending)
    state.mmsPreview?.let { preview ->
        AlertDialog(
            onDismissRequest = { onAction(SmsAction.CloseMmsPreview) },
            title = { Text(stringResource(R.string.mms_preview)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    if (preview.text.isNotEmpty()) Text(preview.text)
                    preview.image?.let { photo ->
                        Image(
                            bitmap = photo.asImageBitmap(),
                            contentDescription = stringResource(R.string.mms_image_attached),
                            modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onAction(SmsAction.CloseMmsPreview) }) { Text(stringResource(R.string.sms_close_emoji)) }
            },
        )
    }
    var exportKey by rememberSaveable { mutableStateOf<String?>(null) }
    var retryKey by rememberSaveable { mutableStateOf<String?>(null) }
    retryKey?.let { key ->
        AlertDialog(
            onDismissRequest = { retryKey = null },
            title = { Text(stringResource(R.string.sms_resend)) },
            text = { Text(stringResource(R.string.sms_resend_description)) },
            confirmButton = {
                TextButton(onClick = {
                    retryKey = null
                    onAction(SmsAction.RetryMms(key))
                }) { Text(stringResource(R.string.sms_resend)) }
            },
            dismissButton = {
                TextButton(onClick = { retryKey = null }) { Text(stringResource(R.string.sms_cancel_send)) }
            },
        )
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.wap.mms-message")) { uri ->
        val key = exportKey
        exportKey = null
        if (uri != null && key != null) onAction(SmsAction.ExportMms(key, uri))
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        item { TextButton(onClick = { onAction(SmsAction.Back) }) { Text(stringResource(R.string.sms_back)) } }
        item { PageHeading(stringResource(R.string.mms_title), stringResource(R.string.mms_description)) }
        if (state.media.isEmpty()) {
            item { Text(stringResource(R.string.mms_empty), style = MaterialTheme.typography.bodyMedium) }
        }
        items(state.media, key = MmsRecord::key, contentType = { "mms_record" }) { record ->
            Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(Space.medium)) {
                    val label = when (record.state) {
                        "ready" -> R.string.mms_ready
                        "downloading" -> R.string.mms_downloading
                        "failed" -> R.string.mms_download_error
                        "sending" -> R.string.mms_sending
                        "sent" -> R.string.mms_sent
                        "send_failed" -> R.string.mms_send_error
                        else -> R.string.mms_pending
                    }
                    Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
                    Text(smsTime(record.receivedAt), style = MaterialTheme.typography.bodySmall)
                    if (record.outgoing || record.state == "ready") {
                        TextButton(onClick = { onAction(SmsAction.PreviewMms(record.key)) }) {
                            Text(stringResource(R.string.mms_preview))
                        }
                    }
                    if (state.access.held && !record.outgoing && record.state != "ready") {
                        TextButton(onClick = { onAction(SmsAction.DownloadMms(record.key)) }) {
                            Text(stringResource(if (record.state == "downloading") R.string.mms_retry else R.string.mms_download))
                        }
                    }
                    if (state.access.canSend && record.outgoing && record.state == "send_failed") {
                        TextButton(onClick = { retryKey = record.key }) {
                            Text(stringResource(R.string.sms_resend))
                        }
                    }
                    val hasMessage = record.outgoing || record.state == "ready"
                    TextButton(onClick = {
                        exportKey = record.key
                        save.launch(if (hasMessage) "message.mms" else "notice.mms")
                    }) {
                        Text(stringResource(if (hasMessage) R.string.mms_export else R.string.mms_export_notice))
                    }
                }
            }
        }
    }
}
