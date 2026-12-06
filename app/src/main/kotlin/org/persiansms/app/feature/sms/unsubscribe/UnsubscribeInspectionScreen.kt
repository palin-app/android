package org.persiansms.app.feature.sms.unsubscribe

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import org.persiansms.app.R
import org.persiansms.app.data.sms.UnsubscribeRecipient
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.CenterLastItem
import org.persiansms.app.design.EmptyState
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.PageToolbar
import org.persiansms.app.design.Space
import org.persiansms.app.design.primaryButtonColors
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsAction.Unsubscribe
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.UnsubscribeMessage
import java.text.NumberFormat

@Composable
internal fun UnsubscribeInspectionScreen(
    inspection: UnsubscribeInspection,
    bulk: BulkUnsubscribeUiState,
    canSend: Boolean,
    onAction: (SmsAction) -> Unit,
) {
    val row = inspection.row
    val sim = inspection.target
    val routeValid = sim != null && sim == bulk.routeFor(row.sourceSim)
    val back = { onAction(Unsubscribe.CloseInspection) }
    val list = rememberLazyListState()
    val history = inspection.history
    val colors = MaterialTheme.colorScheme
    val hasPrevious = inspection.before != null
    val hasNext = history?.next != null
    LaunchedEffect(inspection.before) { list.scrollToItem(0) }

    Column(Modifier.fillMaxSize()) {
        PageToolbar(
            R.string.sms_unsubscribe_inspect_title, Modifier.padding(horizontal = Space.medium, vertical = Space.small),
            onBack = back,
        )
        InlineLoadingProgress(inspection.loading, Modifier.padding(horizontal = Space.medium))
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = list,
            contentPadding = PaddingValues(horizontal = Space.medium, vertical = Space.compact),
            verticalArrangement = if (history?.messages?.isEmpty() == true) {
                CenterLastItem(Space.compact)
            } else {
                Arrangement.spacedBy(Space.compact)
            },
        ) {
            item("recipient", "summary") {
                UnsubscribeInspectionSummary(row, bulk.activeSims.values)
            }
            if (row.recipient.startsWith("individual|")) {
                item("destination", "summary") {
                    AppPanel(color = colors.surfaceContainer) {
                        Column(
                            Modifier.fillMaxWidth().padding(Space.medium),
                            verticalArrangement = Arrangement.spacedBy(Space.small),
                        ) {
                            Text(stringResource(R.string.sms_unsubscribe_instruction_destination), style = MaterialTheme.typography.labelLarge)
                            UnsubscribeAddress(row.address)
                            if (row.individual) {
                                Text(
                                    if (routeValid) {
                                        stringResource(
                                            R.string.sms_unsubscribe_individual_warning,
                                            unsubscribeSimLabel(sim, bulk.activeSims.values),
                                        )
                                    } else {
                                        stringResource(R.string.sms_unsubscribe_review_route)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }
            }
            if (inspection.failed) {
                item("error", "status") {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        Text(stringResource(R.string.sms_unsubscribe_messages_error), color = colors.error)
                        if (history == null) {
                            OutlinedButton(onClick = { onAction(Unsubscribe.RetryInspection) }) {
                                Text(stringResource(R.string.sms_retry))
                            }
                        }
                    }
                }
            }
            if (history != null) {
                items(history.messages, key = UnsubscribeMessage::id, contentType = { "message" }) { message ->
                    UnsubscribeHistoryMessage(message, latest = inspection.before == null && message.id == row.sourceId)
                }
                if (history.messages.isEmpty()) {
                    item("unavailable", "empty") {
                        EmptyState(R.drawable.ic_inbox, stringResource(R.string.sms_unsubscribe_excerpt_unavailable))
                    }
                }
            }
        }
        if (hasPrevious || hasNext || row.individual) {
            HorizontalDivider(color = colors.outlineVariant)
            Surface(color = colors.surfaceContainer) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
                    verticalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    if (hasPrevious || hasNext) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                            OutlinedButton(
                                onClick = { onAction(Unsubscribe.MessagePage(next = false)) },
                                modifier = Modifier.weight(1f).heightIn(min = Space.touch),
                                enabled = !inspection.loading && hasPrevious,
                            ) { Text(stringResource(R.string.sms_unsubscribe_newer_messages)) }
                            OutlinedButton(
                                onClick = { onAction(Unsubscribe.MessagePage(next = true)) },
                                modifier = Modifier.weight(1f).heightIn(min = Space.touch),
                                enabled = !inspection.loading && hasNext,
                            ) { Text(stringResource(R.string.sms_unsubscribe_older_messages)) }
                        }
                    }
                    if (row.individual) {
                        Button(
                            onClick = { onAction(Unsubscribe.ConfirmIndividual) },
                            colors = primaryButtonColors(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch),
                            enabled = canSend && routeValid && inspection.canApprove,
                        ) { Text(stringResource(R.string.sms_unsubscribe_confirm_send)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnsubscribeInspectionSummary(row: UnsubscribeRecipient, sims: Collection<SmsSim>) {
    val colors = MaterialTheme.colorScheme
    val locale = LocalAppLocale.current
    val count = remember(locale, row.messageCount) { NumberFormat.getIntegerInstance(locale).format(row.messageCount) }
    AppPanel(color = colors.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(Space.medium),
            horizontalArrangement = Arrangement.spacedBy(Space.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
            ) {
                Icon(painterResource(R.drawable.ic_sim_card), contentDescription = null, modifier = Modifier.padding(Space.compact))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Text(
                    stringResource(R.string.sms_unsubscribe_instruction_source),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                )
                UnsubscribeAddress(row.sourceAddress ?: row.address, style = MaterialTheme.typography.titleLarge)
                Text(
                    stringResource(R.string.sms_unsubscribe_received_on, unsubscribeSimLabel(row.sourceSim, sims)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    stringResource(R.string.sms_unsubscribe_matching_count, count),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun UnsubscribeHistoryMessage(message: UnsubscribeMessage, latest: Boolean) {
    val colors = MaterialTheme.colorScheme
    val preview = remember(message) { message.preview() }
    var expanded by rememberSaveable(message.id) { mutableStateOf(false) }
    var previewOverflows by remember(message.id) { mutableStateOf(false) }
    val showFull = latest || expanded
    AppPanel(color = colors.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().animateContentSize(tween(AppMotion.layoutMillis, easing = AppMotion.standard))
                .padding(Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            UnsubscribeTimestamp(message.date, style = MaterialTheme.typography.labelMedium)
            UnsubscribeMessageBody(
                if (showFull) message else preview,
                expanded = showFull,
                style = MaterialTheme.typography.bodyLarge,
                onTextLayout = { if (!showFull) previewOverflows = it.hasVisualOverflow },
            )
            if (!latest && (expanded || preview.body != message.body || previewOverflows)) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(stringResource(if (expanded) R.string.sms_unsubscribe_collapse_message else R.string.sms_unsubscribe_expand_message))
                }
            }
        }
    }
}
