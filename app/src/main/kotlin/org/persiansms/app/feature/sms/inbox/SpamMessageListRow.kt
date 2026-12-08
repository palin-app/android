package org.persiansms.app.feature.sms.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppIconButton
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.BubbleColors
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsAvatar
import org.persiansms.app.feature.sms.SmsBubbleText
import org.persiansms.app.feature.sms.SmsIdentity
import org.persiansms.app.feature.sms.SmsTextCache
import org.persiansms.app.feature.sms.inboxOverlayActive
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.feature.sms.messageBubbleShape
import org.persiansms.app.sms.SmsContact
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.retainedSpam

internal val defaultArchiveMessageStyle = ConversationStyle()
private val archiveMessageBubbleShape = messageBubbleShape(leading = true)

@Composable
internal fun SpamMessageListRow(
    message: SmsMessageRow,
    contact: SmsContact?,
    timeLabel: (Long) -> String,
    bubble: BubbleColors,
    textScale: Float,
    textCache: SmsTextCache,
    restoreEnabled: Boolean,
    onAction: (SmsAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var menuOpen by remember(message.id) { mutableStateOf<Boolean?>(null) }
    Row(
        Modifier.fillMaxWidth().padding(bottom = Space.medium).clip(MaterialTheme.shapes.large)
            .combinedClickable(
                onClickLabel = stringResource(R.string.sms_spam_open_conversation),
                onLongClickLabel = stringResource(R.string.sms_message_actions),
                onLongClick = { menuOpen = true },
                onClick = { onAction(SmsAction.OpenThread(message, fromSearch = true, spam = true)) },
            )
            .padding(start = Space.small, top = Space.tiny),
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SmsAvatar(contact, size = 32.dp)
        Column(
            Modifier.weight(1f).padding(top = Space.tiny),
            verticalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SmsIdentity(contact, message.address, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleSmall)
                if (!message.read) {
                    val unread = pluralStringResource(R.plurals.sms_unread, 1, localizedNumber(1))
                    Box(
                        Modifier.size(7.dp).background(colors.tertiary, CircleShape)
                            .semantics { contentDescription = unread },
                    )
                }
            }
            Surface(
                modifier = Modifier.widthIn(max = 440.dp),
                shape = archiveMessageBubbleShape,
                color = bubble.background,
                contentColor = bubble.content,
            ) {
                SmsBubbleText(
                    message, textCache, textScale, Color.Unspecified,
                    Modifier.padding(horizontal = Space.compact, vertical = Space.small),
                )
            }
            Text(
                remember(message.date, timeLabel) { timeLabel(message.date) },
                modifier = Modifier.padding(horizontal = Space.tiny),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
        Box {
            AppIconButton(
                R.drawable.ic_more, R.string.sms_message_actions, { menuOpen = true }, animateIconChanges = false,
            )
            if (menuOpen != null && inboxOverlayActive { menuOpen = null }) AppDropdownMenu(expanded = menuOpen == true, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.diagnostics_report_classification)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_flag), contentDescription = null) },
                    onClick = {
                        menuOpen = false
                        onAction(SmsAction.ReportClassification(message, archived = true))
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sms_not_spam)) },
                    leadingIcon = { Icon(painterResource(R.drawable.ic_inbox), contentDescription = null) },
                    enabled = restoreEnabled && !message.retainedSpam,
                    onClick = {
                        menuOpen = false
                        onAction(SmsAction.ChangeMessageSpam(message.threadId, message.id))
                    },
                )
            }
        }
    }
}
