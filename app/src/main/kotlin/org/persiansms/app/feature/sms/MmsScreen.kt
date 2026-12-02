package org.persiansms.app.feature.sms

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.persiansms.app.R
import org.persiansms.app.data.sms.MmsRecord
import org.persiansms.app.design.ActionSheet
import org.persiansms.app.design.MessageEmptyState
import org.persiansms.app.design.PageToolbar
import org.persiansms.app.design.Space
import org.persiansms.app.design.TonalIcon
import org.persiansms.app.sms.MMS_RETRY_AFTER_MILLIS

private val MmsRecord.downloadRetryAt: Long get() = startedAt + MMS_RETRY_AFTER_MILLIS + 1

@Composable
internal fun MediaList(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    state.mmsPreview?.let { preview ->
        ActionSheet(R.string.mms_preview, onDismiss = { onAction(SmsAction.CloseMmsPreview) }) { _, _ ->
            if (preview.text.isNotEmpty()) Text(preview.text, style = MaterialTheme.typography.bodyLarge)
            preview.image?.let { photo ->
                Image(
                    bitmap = remember(photo) { photo.asImageBitmap() },
                    contentDescription = stringResource(R.string.mms_preview_image),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                    contentScale = ContentScale.Fit,
                )
            }
        }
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
    val deadlines = remember(state.media) {
        state.media.filter { it.state == "downloading" }.map(MmsRecord::downloadRetryAt)
    }
    val now by produceState(System.currentTimeMillis(), deadlines) {
        while (true) {
            val current = System.currentTimeMillis()
            value = current
            val next = deadlines.asSequence().filter { it > current }.minOrNull() ?: break
            delay(next - current)
        }
    }
    Column(Modifier.fillMaxSize()) {
        PageToolbar(R.string.mms_title) { onAction(SmsAction.Back) }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(top = Space.small, bottom = Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            if (state.media.isEmpty()) {
                item("empty", "empty") {
                    MessageEmptyState(
                        R.drawable.ic_attach_image,
                        stringResource(R.string.mms_empty),
                        stringResource(R.string.mms_description),
                    )
                }
            }
            items(state.media, key = MmsRecord::key, contentType = { "mms_record" }) { record ->
                MmsRecordCard(
                    record = record,
                    downloadExpired = now >= record.downloadRetryAt,
                    canDownload = state.access.held,
                    canResend = state.access.canSend,
                    onPreview = { onAction(SmsAction.PreviewMms(record.key)) },
                    onDownload = { onAction(SmsAction.DownloadMms(record.key)) },
                    onResend = { retryKey = record.key },
                    onExport = { hasMessage ->
                        exportKey = record.key
                        save.launch(if (hasMessage) "message.mms" else "notice.mms")
                    },
                )
            }
        }
    }
}

@Composable
private fun MmsRecordCard(
    record: MmsRecord,
    downloadExpired: Boolean,
    canDownload: Boolean,
    canResend: Boolean,
    onPreview: () -> Unit,
    onDownload: () -> Unit,
    onResend: () -> Unit,
    onExport: (Boolean) -> Unit,
) {
    val hasMessage = record.outgoing || record.state == "ready"
    val downloading = record.state == "downloading" && !downloadExpired
    val resendingAvailable = record.outgoing && record.state == "send_failed" && canResend
    val downloadAvailable = canDownload && !hasMessage && !downloading
    val status = when (record.state) {
        "ready" -> R.string.mms_ready
        "downloading" -> if (downloading) R.string.mms_downloading else R.string.mms_download_wait_expired
        "failed" -> R.string.mms_download_failed_label
        "sending" -> R.string.mms_sending
        "sent" -> R.string.mms_sent
        "send_failed" -> R.string.mms_send_failed_label
        else -> R.string.mms_pending
    }
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLow) {
        Column(
            Modifier.fillMaxWidth().padding(Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TonalIcon(R.drawable.ic_attach_image)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                    Text(
                        stringResource(status),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (record.state == "failed" || record.state == "send_failed") colors.error else colors.onSurface,
                    )
                    Text(smsTime(record.receivedAt), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            if (downloading || record.state == "sending") LinearProgressIndicator(Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                when {
                    resendingAvailable -> {
                        FilledTonalButton(onClick = onResend) { Text(stringResource(R.string.sms_resend)) }
                        TextButton(onClick = onPreview) { Text(stringResource(R.string.mms_preview)) }
                    }
                    hasMessage -> FilledTonalButton(onClick = onPreview) { Text(stringResource(R.string.mms_preview)) }
                    downloadAvailable -> FilledTonalButton(onClick = onDownload) {
                        Text(stringResource(if (record.state == "pending") R.string.mms_download else R.string.mms_retry))
                    }
                }
                TextButton(onClick = { onExport(hasMessage) }) {
                    Text(stringResource(if (hasMessage) R.string.mms_export else R.string.mms_export_notice))
                }
            }
        }
    }
}
