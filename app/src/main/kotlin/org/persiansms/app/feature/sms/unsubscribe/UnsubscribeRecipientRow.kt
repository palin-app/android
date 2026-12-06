package org.persiansms.app.feature.sms.unsubscribe

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.data.sms.UnsubscribeRecipient
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.SmsSelectionMark
import org.persiansms.app.sms.SmsSim
import java.text.NumberFormat

@Composable
internal fun UnsubscribeRecipientRow(
    row: UnsubscribeRecipient,
    bulk: BulkUnsubscribeUiState,
    checked: Boolean,
    enabled: Boolean,
    first: Boolean,
    last: Boolean,
    toggle: () -> Unit,
    inspect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (checked) colors.secondaryContainer else colors.surfaceContainer,
        animationSpec = tween(AppMotion.feedbackMillis, easing = AppMotion.standard),
        label = "recipient selection",
    )
    val top = if (first) Space.gutter else 0.dp
    val bottom = if (last) Space.gutter else 0.dp
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
        color = container,
        contentColor = colors.onSurface,
    ) {
        val available = row.selectable && bulk.destinationFor(row)?.let(bulk.available::containsKey) == true
        val modifier = if (available) Modifier.toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = { toggle() })
        else Modifier
        Column {
            Column(
                modifier.fillMaxWidth().heightIn(min = Space.touch).padding(horizontal = Space.medium, vertical = Space.compact),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                val locale = LocalAppLocale.current
                val count = remember(locale, row.messageCount) { NumberFormat.getIntegerInstance(locale).format(row.messageCount) }
                val quantity = row.messageCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        UnsubscribeAddress(row.address, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        pluralStringResource(R.plurals.sms_unsubscribe_card_count, quantity, count),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    if (available) SmsSelectionMark(checked, enabled)
                }
                val source = row.sourceAddress
                if (source != null && row.recipient.startsWith("individual|")) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.tiny)) {
                        Text(
                            stringResource(R.string.sms_unsubscribe_instruction_source),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        UnsubscribeAddress(source, style = MaterialTheme.typography.bodySmall)
                    }
                }
                val sims = bulk.activeSims.values
                val latest = row.latestMatch()
                val assigned = bulk.assignments[row.sourceSim]
                if (latest != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Space.compact),
                        verticalArrangement = Arrangement.spacedBy(Space.tiny),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        val simLabel = unsubscribeSimLabel(row.sourceSim, sims)
                        val receivedOn = stringResource(R.string.sms_unsubscribe_received_on, simLabel)
                        Row(
                            Modifier.clearAndSetSemantics { contentDescription = receivedOn },
                            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                painterResource(R.drawable.ic_sim_card),
                                contentDescription = null,
                                modifier = Modifier.size(Space.medium),
                                tint = colors.onSurfaceVariant,
                            )
                            Text(simLabel, style = MaterialTheme.typography.labelMedium)
                        }
                        UnsubscribeTimestamp(latest.sourceDate)
                        if (assigned != null) {
                            UnsubscribeCardDetail(stringResource(R.string.sms_unsubscribe_send_from, unsubscribeSimLabel(assigned, sims)))
                        }
                    }
                    val previews = bulk.previews
                    val preview = previews?.get(latest)
                    when {
                        preview != null -> UnsubscribeMessageBody(preview, expanded = false)
                        previews != null && !bulk.previewsLoading ->
                            UnsubscribeCardDetail(stringResource(R.string.sms_unsubscribe_excerpt_unavailable))
                    }
                }
                UnsubscribeAttemptDetails(row, sims, latest?.sim, assigned?.id)
            }
            if (row.sourceId != null) {
                HorizontalDivider(Modifier.padding(horizontal = Space.medium), color = colors.outlineVariant)
                Surface(
                    onClick = inspect,
                    modifier = Modifier.fillMaxWidth().semantics { role = Role.Button },
                    color = Color.Transparent,
                ) {
                    Row(
                        Modifier.heightIn(min = Space.touch).padding(horizontal = Space.medium, vertical = Space.small),
                        horizontalArrangement = Arrangement.spacedBy(Space.compact),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(if (row.individual) R.string.sms_unsubscribe_inspect else R.string.sms_unsubscribe_view_messages),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Icon(painterResource(R.drawable.ic_arrow_forward), contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
            }
            if (!last) AppPanelDivider()
        }
    }
}

@Composable
private fun UnsubscribeAttemptDetails(
    row: UnsubscribeRecipient,
    sims: Collection<SmsSim>,
    receivingSim: Int?,
    assignedSim: Int?,
) {
    val status = when (row.state) {
        "pending" -> R.string.sms_unsubscribe_pending
        "sending" -> R.string.sms_unsubscribe_waiting
        "sent" -> when (row.delivered) {
            true -> R.string.sms_unsubscribe_delivered
            false -> R.string.sms_unsubscribe_delivery_failed
            null -> R.string.sms_unsubscribe_sent
        }
        "failed" -> R.string.sms_unsubscribe_failed
        "uncertain" -> R.string.sms_unsubscribe_uncertain
        "skipped" -> R.string.sms_unsubscribe_skipped
        else -> null
    }
    val attemptSim = row.lastAttemptSim?.takeUnless { it == receivingSim || it == assignedSim }
    if (status != null || attemptSim != null) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalArrangement = Arrangement.spacedBy(Space.tiny),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (status != null) UnsubscribeStatusTag(status)
            row.startedAt?.let { UnsubscribeTimestamp(it) }
            if (attemptSim != null) {
                UnsubscribeCardDetail(stringResource(R.string.sms_unsubscribe_attempt_sim, unsubscribeSimLabel(attemptSim, sims)))
            }
        }
    }
    row.confirmedAt?.let {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), itemVerticalAlignment = Alignment.CenterVertically) {
            UnsubscribeStatusTag(R.string.sms_unsubscribe_confirmed)
            UnsubscribeTimestamp(it)
        }
    }
}

@Composable
private fun UnsubscribeStatusTag(status: Int) {
    val colors = MaterialTheme.colorScheme
    val (container, content) = when (status) {
        R.string.sms_unsubscribe_failed,
        R.string.sms_unsubscribe_delivery_failed -> colors.errorContainer to colors.onErrorContainer
        R.string.sms_unsubscribe_uncertain -> colors.tertiaryContainer to colors.onTertiaryContainer
        R.string.sms_unsubscribe_delivered,
        R.string.sms_unsubscribe_confirmed -> colors.primaryContainer to colors.onPrimaryContainer
        else -> colors.surfaceContainerHighest to colors.onSurface
    }
    Surface(shape = MaterialTheme.shapes.small, color = container, contentColor = content) {
        Text(
            stringResource(status),
            modifier = Modifier.padding(horizontal = Space.small, vertical = Space.tiny),
            style = MaterialTheme.typography.labelMedium,
        )
    }
}

@Composable
private fun UnsubscribeCardDetail(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
}
