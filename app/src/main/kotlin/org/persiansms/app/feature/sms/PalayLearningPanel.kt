package org.persiansms.app.feature.sms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.DestinationRow
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.Space
import org.persiansms.app.sms.PalayLearningOverview
import org.persiansms.app.sms.PalayTrainingKind
import org.persiansms.app.sms.classification.PalayAdaptiveModel
import org.persiansms.app.sms.classification.PalayModel

@Composable
internal fun PalayLearningPanel(
    state: AdaptiveSpamState,
    summary: PalayLearningOverview,
    ui: SmsUiState,
    showHistory: Boolean,
    onHistory: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val dispatch by rememberUpdatedState(onAction)
    if (showHistory) DisposableEffect(Unit) {
        dispatch(SmsAction.ShowPalayHistory(true))
        onDispose { dispatch(SmsAction.ShowPalayHistory(false)) }
    }
    var pending by remember { mutableStateOf<Pair<Int, SmsAction.Adaptive>?>(null) }
    pending?.let { (title, action) ->
        AppAlertDialog(
            onDismissRequest = { pending = null },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(title)) },
            text = { Text(stringResource(R.string.sms_palay_edit_note)) },
            confirmButton = {
                TextButton(onClick = {
                    pending = null
                    onAction(action)
                }) { Text(stringResource(title)) }
            },
            dismissButton = {
                TextButton(onClick = { pending = null }) { Text(stringResource(R.string.sms_adaptive_cancel)) }
            },
        )
    }
    Column {
        val history = ui.palayHistory
        val busy = ui.adaptiveSpamBusy
        InlineLoadingProgress(busy || showHistory && history?.loading == true, Modifier.padding(horizontal = Space.medium))
        if (ui.adaptiveSpamActionFailed || showHistory && history?.failed == true) {
            Text(
                stringResource(if (ui.adaptiveSpamActionFailed) R.string.sms_adaptive_action_failed else R.string.sms_adaptive_load_failed),
                Modifier.padding(horizontal = Space.medium), color = MaterialTheme.colorScheme.error,
            )
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            if (showHistory) {
                items(history?.entries.orEmpty(), key = { it.id }) { entry ->
                    SpamToolCard {
                        Text(stringResource(palayLabel(entry.spam)), style = MaterialTheme.typography.titleMedium)
                        Text(smsTime(entry.reviewedAt), style = MaterialTheme.typography.bodySmall)
                        Text(entry.body ?: stringResource(R.string.sms_palay_message_unavailable))
                        TextButton(enabled = !busy, onClick = {
                            pending = R.string.sms_palay_remove_feedback to SmsAction.Adaptive.RemoveFeedback(entry.id)
                        }) { Text(stringResource(R.string.sms_palay_remove_feedback)) }
                    }
                }
                if (history != null && !history.loading) item("history-footer") {
                    if (history.entries.isEmpty() && history.complete) {
                        Text(stringResource(R.string.sms_palay_no_feedback))
                    } else if (!history.complete) {
                        TextButton(onClick = { onAction(SmsAction.MorePalayHistory) }) {
                            Text(stringResource(R.string.sms_palay_more))
                        }
                    }
                }
            } else {
                item("settings") {
                    SpamToolCard {
                        Text(
                            stringResource(R.string.sms_palay_version, PalayModel.RELEASE_VERSION, localizedNumber(PalayAdaptiveModel.VERSION)),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        AdaptiveToggle(
                            stringResource(R.string.sms_adaptive_learning), stringResource(R.string.sms_adaptive_learning_description),
                            state.learning, !busy,
                        ) { onAction(SmsAction.Adaptive.Learning(it)) }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        AdaptiveToggle(
                            stringResource(R.string.sms_adaptive_history), stringResource(R.string.sms_adaptive_history_description),
                            state.history, !busy,
                        ) { onAction(SmsAction.Adaptive.History(it)) }
                    }
                }
                item("activity") {
                    SpamToolCard {
                        Text(stringResource(R.string.sms_adaptive_overview), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.sms_palay_positive, localizedNumber(summary.positive)))
                        Text(stringResource(R.string.sms_palay_negative, localizedNumber(summary.negative)))
                        Text(stringResource(R.string.sms_palay_effective, localizedNumber(summary.effective)))
                        Text(stringResource(R.string.sms_palay_influenced, localizedNumber(summary.influenced)))
                        if (state.learning && summary.updating) Text(stringResource(R.string.sms_palay_updating))
                        summary.trainedAt?.let { Text(stringResource(R.string.sms_palay_last_update, smsTime(it))) }
                        if (summary.full) Text(stringResource(R.string.sms_palay_feedback_full), color = MaterialTheme.colorScheme.error)
                    }
                }
                item("history") {
                    DestinationRow(R.string.sms_palay_history, null, R.drawable.ic_thread_category, !busy, onClick = onHistory)
                }
                item("export") {
                    DestinationRow(R.string.sms_palay_export, null, R.drawable.ic_filter, ui.access.read && !busy) {
                        onAction(SmsAction.PalayExport.Open)
                    }
                }
                item("actions") {
                    Column {
                        TextButton(enabled = state.canUndo && !busy, onClick = {
                            pending = R.string.sms_adaptive_undo to SmsAction.Adaptive.Undo
                        }) { Text(stringResource(R.string.sms_adaptive_undo)) }
                        TextButton(enabled = !busy, onClick = {
                            pending = R.string.sms_palay_reset to SmsAction.Adaptive.Reset
                        }) { Text(stringResource(R.string.sms_palay_reset), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PalayTrainingDialog(state: PalayExportUi, onAction: (SmsAction) -> Unit) {
    val preview = state.preview
    val canExport = !state.busy && state.selected.isNotEmpty()
    AppAlertDialog(
        onDismissRequest = { onAction(SmsAction.PalayExport.Close) },
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(R.string.sms_palay_export)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                InlineLoadingProgress(state.busy)
                if (state.failed) Text(stringResource(R.string.sms_palay_export_failed), color = MaterialTheme.colorScheme.error)
                if (preview != null) {
                    Text(stringResource(R.string.sms_palay_export_review))
                    Text(stringResource(R.string.sms_palay_export_counts, localizedNumber(state.selected.size), localizedNumber(preview.privacyExcluded)))
                    if (preview.samples.isEmpty()) Text(stringResource(R.string.sms_palay_export_empty))
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(preview.samples, key = { it.id }) { sample ->
                            val checked = sample.id in state.selected
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = Space.touch)
                                    .toggleable(checked, enabled = !state.busy, role = Role.Checkbox) {
                                        onAction(SmsAction.PalayExport.Toggle(sample.id))
                                    }.padding(vertical = Space.small),
                                horizontalArrangement = Arrangement.spacedBy(Space.small),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Checkbox(checked, onCheckedChange = null, enabled = !state.busy)
                                Column(Modifier.weight(1f)) {
                                    val label = when (sample.kind) {
                                        PalayTrainingKind.FALSE_NEGATIVE -> R.string.sms_palay_false_negative
                                        PalayTrainingKind.FALSE_POSITIVE -> R.string.sms_palay_false_positive
                                        PalayTrainingKind.HUMAN_LABEL -> palayLabel(sample.spam)
                                    }
                                    Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
                                    Text(sample.text, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = canExport, onClick = { onAction(SmsAction.PalayExport.PickDestination) }) {
                Text(stringResource(R.string.sms_palay_export_save))
            }
        },
        dismissButton = {
            TextButton(enabled = canExport, onClick = { onAction(SmsAction.PalayExport.Share) }) {
                Text(stringResource(R.string.sms_palay_export_share))
            }
            TextButton(enabled = !state.busy, onClick = { onAction(SmsAction.PalayExport.Close) }) {
                Text(stringResource(R.string.sms_adaptive_cancel))
            }
        },
    )
}

private fun palayLabel(spam: Boolean): Int = if (spam) R.string.sms_palay_label_spam else R.string.sms_palay_label_ham
