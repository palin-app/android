package org.persiansms.app.feature.sms

import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.persiansms.app.R
import org.persiansms.app.design.AppIconButton
import org.persiansms.app.design.Space
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.copySensitive
import java.util.Date

@Composable
internal fun FullMessageReader(
    message: SmsMessageRow,
    cache: SmsTextCache,
    textScale: Float,
    dateContext: SmsDateContext,
    clipboard: ClipboardManager?,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val copyLabel = stringResource(R.string.sms_clip_label)
    val codeLabel = stringResource(R.string.sms_copy_otp)
    val shareLabel = stringResource(R.string.sms_share_message)
    val sender = if (message.delivery == SmsDelivery.Received) message.address else stringResource(R.string.sms_notification_you)
    val formatter = rememberSmsDateFormatter("yMMMd", zone = dateContext.zone)
    val timeLabel = rememberMessageTimeLabel(dateContext.zone)
    val timestamp = remember(message.date, formatter, timeLabel) { "${timeLabel(message.date)} · ${formatter.format(Date(message.date))}" }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Space.small, vertical = Space.compact),
                        horizontalArrangement = Arrangement.spacedBy(Space.compact),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIconButton(R.drawable.ic_back, R.string.sms_back, onClose, tonalContainerColor = colors.surfaceContainerHigh)
                        Column(Modifier.weight(1f)) {
                            Text(sender, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(timestamp, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    SelectionContainer(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
                        SmsBubbleText(
                            message, cache, textScale, colors.primary,
                            Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
                            codeClipboard = clipboard, codeLabel = codeLabel,
                        )
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Space.small, vertical = Space.compact),
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        TextButton(onClick = { clipboard?.copySensitive(copyLabel, message.body) }, enabled = clipboard != null) {
                            Text(stringResource(R.string.sms_copy_message))
                        }
                        TextButton(onClick = {
                            val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message.body)
                            context.startActivity(Intent.createChooser(intent, shareLabel))
                        }) { Text(shareLabel) }
                    }
                }
            }
        }
    }
}
