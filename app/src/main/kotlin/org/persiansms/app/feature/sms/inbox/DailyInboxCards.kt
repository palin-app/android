package org.persiansms.app.feature.sms.inbox

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.persiansms.app.R
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.DailyInboxSection
import org.persiansms.app.feature.sms.count
import org.persiansms.app.feature.sms.icon
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.feature.sms.title
import org.persiansms.app.sms.DailyInboxCounts

private val dailyInboxArrowSize = 14.dp

@Composable
internal fun DailyInboxCards(counts: DailyInboxCounts?, enabled: Boolean, onSelect: (DailyInboxSection) -> Unit) {
    val labelStyle = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 18.sp)
    val textMeasurer = rememberTextMeasurer(cacheSize = 2)
    val inboxLabel = stringResource(DailyInboxSection.Inbox.title)
    val spamLabel = stringResource(DailyInboxSection.Spam.title)
    val density = LocalDensity.current
    val labelWidth = remember(textMeasurer, inboxLabel, spamLabel, labelStyle, density) {
        val width = maxOf(
            textMeasurer.measure(inboxLabel, labelStyle, maxLines = 1).size.width,
            textMeasurer.measure(spamLabel, labelStyle, maxLines = 1).size.width,
        )
        with(density) { width.toDp() }
    }
    val arrowWidth = if (enabled) dailyInboxArrowSize + Space.tiny else 0.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth - Space.small) / 2
        val availableLabelWidth = cardWidth - arrowWidth - Space.large - Space.small * 3
        val labelScale = (availableLabelWidth / labelWidth).coerceIn(0.83f, 1f)
        val fittedStyle = labelStyle.copy(fontSize = labelStyle.fontSize * labelScale)
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            DailyInboxSection.entries.forEach { section ->
                DailyInboxCard(
                    stringResource(section.title), fittedStyle, section.icon, section.count(counts), enabled,
                    Modifier.weight(1f).fillMaxHeight(),
                ) { onSelect(section) }
            }
        }
    }
}

@Composable
private fun DailyInboxCard(
    label: String,
    labelStyle: TextStyle,
    @DrawableRes icon: Int,
    count: Int?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val contentColor = colors.onTertiaryContainer
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = colors.tertiaryContainer,
        contentColor = contentColor,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(Space.small)
                .semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.tiny)) {
                    Text(
                        label, Modifier.weight(1f, fill = false),
                        style = labelStyle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (enabled) {
                        Icon(
                            painterResource(R.drawable.ic_arrow_forward),
                            contentDescription = null,
                            modifier = Modifier.size(dailyInboxArrowSize),
                        )
                    }
                }
                val countModifier = if (count == null) {
                    val unavailable = stringResource(R.string.sms_today_count_unavailable)
                    Modifier.clearAndSetSemantics { contentDescription = unavailable }
                } else Modifier
                Text(
                    if (count == null) "—" else localizedNumber(count),
                    modifier = countModifier,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium),
                )
            }
            Box(
                Modifier.size(Space.large).background(contentColor.copy(alpha = 0.09f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
    }
}
