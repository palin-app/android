package org.persiansms.app.feature.sms

import android.content.ClipboardManager
import android.icu.text.DateFormat as LocalizedDateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.Space
import org.persiansms.app.design.chatPalette
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.copySensitive
import org.persiansms.app.sms.retainedSpam
import java.util.Date

@Composable
internal fun MessageBubble(
    message: SmsMessageRow,
    spam: Boolean,
    onAction: (SmsAction) -> Unit,
    clipboard: ClipboardManager?,
    time: String,
    textCache: SmsTextCache,
    alignToStart: Boolean,
    textScale: Float = 1f,
    bubble: BubbleColors,
    shape: RoundedCornerShape,
    stampColor: Color,
    stampBackground: Color?,
    selectedForAction: Boolean? = null,
    spamActionEnabled: Boolean = true,
    deleteEnabled: Boolean = false,
    onOpenFullMessage: () -> Unit,
) {
    val actions = stringResource(R.string.sms_message_actions)
    val clipLabel = stringResource(R.string.sms_clip_label)
    val codeLabel = stringResource(R.string.sms_copy_otp)
    var menu by remember(message.id) { mutableStateOf<Boolean?>(null) }
    var confirmRetry by rememberSaveable(message.id) { mutableStateOf(false) }
    var hasMore by remember(message.body) { mutableStateOf(false) }
    val selection = if (selectedForAction == null || message.retainedSpam) Modifier else Modifier.selectable(selectedForAction) {
        onAction(SmsAction.SelectThreadMessage(message.threadId, message.id))
    }
    Row(
        Modifier.fillMaxWidth().then(selection),
        horizontalArrangement = Arrangement.spacedBy(Space.tiny, if (alignToStart) Alignment.Start else Alignment.End),
        verticalAlignment = Alignment.Bottom,
    ) {
        if (selectedForAction != null) SmsSelectionMark(
            checked = selectedForAction,
            enabled = true,
            modifier = Modifier.align(Alignment.CenterVertically).padding(horizontal = Space.small),
        )
        if (!alignToStart) MessageStampLabel(time, message.delivery, Modifier.weight(0.24f, fill = false), stampColor, stampBackground)
        Surface(
            modifier = Modifier.weight(0.74f, fill = false),
            color = bubble.background,
            contentColor = bubble.content,
            shape = shape,
        ) {
            Box {
                Column(
                    if (selectedForAction == null) Modifier.combinedClickable(
                        onClickLabel = if (hasMore) stringResource(R.string.sms_view_full_message) else actions,
                        onLongClickLabel = actions,
                        onLongClick = { menu = true },
                        onClick = { if (hasMore) onOpenFullMessage() else menu = true },
                    ) else Modifier,
                ) {
                    SmsBubbleText(
                        message, textCache, textScale,
                        if (selectedForAction == null) bubble.link else Color.Unspecified,
                        Modifier.padding(horizontal = Space.compact, vertical = Space.small),
                        codeClipboard = clipboard.takeIf { selectedForAction == null },
                        codeLabel = codeLabel,
                        maxLines = 10,
                        onTextLayout = { hasMore = it.hasVisualOverflow },
                    )
                    if (hasMore && selectedForAction == null) {
                        HorizontalDivider(Modifier.padding(horizontal = Space.compact), color = bubble.content.copy(alpha = 0.22f))
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Space.compact).heightIn(min = Space.touch),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(stringResource(R.string.sms_view_full_message), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                            Icon(painterResource(R.drawable.ic_arrow_forward), null, Modifier.size(18.dp))
                        }
                    }
                }
                if (menu != null) AppDropdownMenu(expanded = menu == true && selectedForAction == null, onDismissRequest = { menu = false }) {
                    if (!spam && (message.delivery == SmsDelivery.Failed || message.delivery == SmsDelivery.DeliveryFailed)) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sms_resend)) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_resend), contentDescription = null) },
                            onClick = {
                                menu = false
                                confirmRetry = true
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sms_copy_message)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_copy), contentDescription = null) },
                        onClick = { menu = false; clipboard?.copySensitive(clipLabel, message.body) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(if (spam) R.string.sms_not_spam else R.string.sms_move_to_spam)) },
                        leadingIcon = { Icon(painterResource(if (spam) R.drawable.ic_inbox else R.drawable.ic_spam), null) },
                        enabled = spamActionEnabled && !message.retainedSpam,
                        onClick = { menu = false; onAction(SmsAction.ChangeMessageSpam(message.threadId, message.id)) },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.sms_thread_select_messages)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_select), null) },
                        enabled = spamActionEnabled && !message.retainedSpam,
                        onClick = { menu = false; onAction(SmsAction.SelectThreadMessage(message.threadId, message.id)) },
                    )
                    if (deleteEnabled && !message.retainedSpam) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.sms_inbox_delete_confirm_button), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_delete), null, tint = MaterialTheme.colorScheme.error) },
                            onClick = { menu = false; onAction(SmsAction.RequestMessageDelete(message.threadId, message.id)) },
                        )
                    }
                }
            }
        }
        if (alignToStart) MessageStampLabel(time, message.delivery, Modifier.weight(0.24f, fill = false), stampColor, stampBackground)
    }
    if (confirmRetry && selectedForAction == null) {
        AppAlertDialog(
            onDismissRequest = { confirmRetry = false },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.sms_resend)) },
            text = { Text(stringResource(R.string.sms_resend_description)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRetry = false
                    onAction(SmsAction.RetryFailedSms(message))
                }) { Text(stringResource(R.string.sms_resend)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRetry = false }) { Text(stringResource(R.string.sms_cancel_send)) }
            },
        )
    }
}

internal fun messageBubbleShape(radius: Int = 20) = RoundedCornerShape(radius.dp)

@Composable
internal fun SmsBubbleText(
    message: SmsMessageRow,
    cache: SmsTextCache,
    textScale: Float,
    linkColor: Color,
    modifier: Modifier = Modifier,
    codeClipboard: ClipboardManager? = null,
    codeLabel: String = "",
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val base = smsBodyText(message, cache, linkColor)
    val code = message.bodyFormat?.verificationCode
    val annotated = remember(base, message.body, code, codeClipboard, codeLabel, linkColor) {
        if (code == null || codeClipboard == null) base else buildAnnotatedString {
            if (base == null) append(message.body) else append(base)
            val style = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
            addLink(LinkAnnotation.Clickable("copy-verification-code", style) {
                codeClipboard.copySensitive(codeLabel, message.body.substring(code))
            }, code.first, code.last + 1)
        }
    }
    if (annotated != null) {
        SmsBubbleText(annotated, textScale, modifier, maxLines, onTextLayout)
    } else {
        Text(
            message.body,
            modifier = modifier,
            style = smsBubbleTextStyle(textScale),
            textAlign = TextAlign.Start,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = onTextLayout,
        )
    }
}

@Composable
private fun smsBubbleTextStyle(textScale: Float): androidx.compose.ui.text.TextStyle {
    val style = MaterialTheme.typography.bodyLarge
    return remember(style, textScale) { style.copy(fontSize = style.fontSize * textScale, lineHeight = 26.sp * textScale) }
}

@Composable
internal fun SmsBubbleText(
    body: AnnotatedString, textScale: Float, modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE, onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    Text(
        body,
        modifier = modifier,
        style = smsBubbleTextStyle(textScale),
        textAlign = TextAlign.Start,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = onTextLayout,
    )
}

@Composable
internal fun MessageStamp(
    message: SmsMessageRow, formatter: LocalizedDateFormat, modifier: Modifier = Modifier,
    color: Color = Color.Unspecified, background: Color? = null,
) {
    val time = remember(message.date, formatter) { formatter.format(Date(message.date)) }
    MessageStampLabel(time, message.delivery, modifier, color, background)
}

@Composable
private fun MessageStampLabel(time: String, delivery: SmsDelivery, modifier: Modifier, color: Color, background: Color?) {
    val stamp = if (background == null) modifier.padding(horizontal = 2.dp, vertical = Space.tiny)
    else modifier.then(metadataBackplate(background))
    val textColor = if (color == Color.Unspecified) chatPalette().metadata else color
    val bodySmall = MaterialTheme.typography.bodySmall
    val style = remember(bodySmall) { bodySmall.copy(lineHeight = 18.sp) }
    when (delivery) {
        SmsDelivery.Failed, SmsDelivery.DeliveryFailed -> {
            val colors = MaterialTheme.colorScheme
            val label = if (delivery == SmsDelivery.Failed) R.string.sms_failed else R.string.sms_delivery_failed
            Column(stamp, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(time, style = style, color = textColor)
                Box(
                    Modifier.size(20.dp).background(colors.errorContainer, CircleShape)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_message_error),
                        contentDescription = stringResource(label),
                        modifier = Modifier.size(14.dp),
                        tint = colors.onErrorContainer,
                    )
                }
            }
        }
        SmsDelivery.Sending -> Column(stamp, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(time, style = style, color = textColor)
            Text(stringResource(R.string.sms_sending), style = style, color = textColor, textAlign = TextAlign.Center)
        }
        else -> Text(time, modifier = stamp, style = style, color = textColor)
    }
}

internal fun metadataBackplate(color: Color?): Modifier =
    if (color == null) Modifier else Modifier.background(color, CircleShape).padding(horizontal = 10.dp, vertical = 6.dp)

