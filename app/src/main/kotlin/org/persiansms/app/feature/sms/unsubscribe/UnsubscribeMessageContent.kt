package org.persiansms.app.feature.sms.unsubscribe

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import org.persiansms.app.R
import org.persiansms.app.feature.sms.rememberMessageClock
import org.persiansms.app.feature.sms.rememberSmsDateFormatter
import org.persiansms.app.sms.UnsubscribeMessage
import java.util.Date

@Composable
internal fun UnsubscribeTimestamp(timestamp: Long, style: TextStyle = MaterialTheme.typography.bodySmall) {
    val dateFormatter = rememberSmsDateFormatter("yMMMMd")
    val clock = rememberMessageClock()
    val (date, time) = remember(timestamp, dateFormatter, clock) {
        val instant = Date(timestamp)
        dateFormatter.format(instant) to clock.format(instant)
    }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextDirection.Rtl else TextDirection.Ltr
    Text(
        stringResource(R.string.sms_unsubscribe_date_time, "\u2068$date\u2069", "\u2068$time\u2069"),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        style = style.copy(textDirection = direction),
    )
}

@Composable
internal fun UnsubscribeMessageBody(
    message: UnsubscribeMessage,
    expanded: Boolean,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val highlighted = remember(message, colors.tertiaryContainer, colors.onTertiaryContainer) {
        buildAnnotatedString {
            append(message.body)
            addStyle(
                SpanStyle(
                    color = colors.onTertiaryContainer,
                    background = colors.tertiaryContainer,
                    fontWeight = FontWeight.SemiBold,
                ),
                message.instruction.first,
                message.instruction.last + 1,
            )
        }
    }
    Text(
        highlighted,
        style = style,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
        onTextLayout = onTextLayout,
    )
}

@Composable
internal fun UnsubscribeAddress(address: String, style: TextStyle = MaterialTheme.typography.titleSmall) {
    val visible = remember(address) { address.filterNot { Character.getType(it) == Character.FORMAT.toInt() } }
    Text(visible, style = style.copy(textDirection = TextDirection.Ltr))
}
