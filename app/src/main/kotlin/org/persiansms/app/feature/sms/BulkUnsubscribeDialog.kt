package org.persiansms.app.feature.sms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.data.sms.UnsubscribeProgress
import org.persiansms.app.data.sms.UnsubscribeRecipient
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.SmsAction.Unsubscribe
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.UnsubscribeControl
import java.text.NumberFormat

@Composable
internal fun BulkUnsubscribeDialog(state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val bulk = state.unsubscribe
    val progress = bulk.progress
    val rows = bulk.rows.orEmpty()
    val activeSim = state.sims.any { it.id == bulk.sim }
    val canSelect = bulk.scanned && !bulk.scanning && !bulk.active && !bulk.busy && activeSim && state.access.canSend
    val canReview = canSelect && bulk.selected.isNotEmpty()
    var confirmSend by rememberSaveable { mutableStateOf(false) }
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    val close = { onAction(Unsubscribe.Close) }

    AlertDialog(
        onDismissRequest = close,
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(R.string.sms_unsubscribe_title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                item("description") {
                    Text(stringResource(R.string.sms_unsubscribe_description))
                }
                if (progress != null) {
                    item("progress") {
                        UnsubscribeProgressPanel(progress, state.sims)
                        if (bulk.active) {
                            TextButton(onClick = { confirmCancel = true }, enabled = !bulk.busy) {
                                Text(stringResource(R.string.sms_unsubscribe_cancel_queue))
                            }
                        }
                        HorizontalDivider()
                    }
                }
                item("sim") {
                    UnsubscribeSimPicker(bulk, state.sims) { onAction(Unsubscribe.SelectSim(it)) }
                    if (!state.access.sims) {
                        TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }) {
                            Text(stringResource(R.string.sms_sim_access_request))
                        }
                    }
                }
                if (activeSim && bulk.eligibleCount > 0) {
                    item("select") {
                        val allSelected = bulk.selected.size == bulk.eligibleCount
                        TextButton(onClick = { onAction(Unsubscribe.ToggleAll) }, enabled = canSelect) {
                            Text(stringResource(if (allSelected) R.string.sms_unsubscribe_clear_all else R.string.sms_unsubscribe_select_all))
                        }
                    }
                }
                item("selection_summary") {
                    UnsubscribeSelectionSummary(bulk)
                }
                if (!state.access.canSend) {
                    item("access") { Text(stringResource(R.string.sms_unsubscribe_access)) }
                }
                if (bulk.error) {
                    item("error") {
                        Text(stringResource(R.string.sms_unsubscribe_error), color = MaterialTheme.colorScheme.error)
                    }
                }
                if (bulk.scanning || (bulk.sim != null && bulk.rows == null)) {
                    item("loading") {
                        Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                            if (bulk.scanning) Text(stringResource(R.string.sms_unsubscribe_scanning))
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                    }
                } else {
                    item("scan") {
                        TextButton(onClick = { onAction(Unsubscribe.Scan) }, enabled = !bulk.busy && state.access.read) {
                            Text(stringResource(R.string.sms_unsubscribe_scan))
                        }
                    }
                    if (bulk.sim != null && rows.isEmpty() && bulk.scanned) {
                        item("empty") { Text(stringResource(R.string.sms_unsubscribe_empty)) }
                    }
                }
                items(rows, key = { "recipient-" + it.recipient }, contentType = { "recipient" }) { row ->
                    val checked = row.recipient in bulk.selected
                    UnsubscribeRecipientRow(
                        row, checked, canSelect,
                        toggle = { onAction(Unsubscribe.Toggle(row.recipient)) },
                        inspect = { onAction(Unsubscribe.Inspect(row.recipient)) },
                    )
                }
                if (bulk.hasNextPage || bulk.hasPreviousPage) {
                    item("pages") {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = { onAction(Unsubscribe.Page(false)) }, enabled = bulk.hasPreviousPage) {
                                Text(stringResource(R.string.sms_unsubscribe_previous))
                            }
                            TextButton(onClick = { onAction(Unsubscribe.Page(true)) }, enabled = bulk.hasNextPage) {
                                Text(stringResource(R.string.sms_unsubscribe_next))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (progress?.status) {
                "running" -> TextButton(
                    onClick = { onAction(Unsubscribe.Change(UnsubscribeControl.Pause)) },
                    enabled = !bulk.busy,
                ) { Text(stringResource(R.string.sms_scan_pause)) }
                "paused" -> TextButton(
                    onClick = { onAction(Unsubscribe.Change(UnsubscribeControl.Resume)) },
                    enabled = !bulk.busy && state.access.canSend && state.sims.any { it.id == progress?.sim },
                ) { Text(stringResource(R.string.sms_scan_resume)) }
                "stopped" -> Unit
                else -> TextButton(onClick = { confirmSend = true }, enabled = canReview) {
                    Text(stringResource(R.string.sms_unsubscribe_review, localizedNumber(bulk.selected.size)))
                }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.sms_scan_close)) } },
    )

    val sim = bulk.sim
    if (sim != null && bulk.inspection != null) {
        UnsubscribeInspectionDialog(bulk.inspection, sim, state.sims, canSelect, onAction)
    }
    if (confirmSend && sim != null) {
        AlertDialog(
            onDismissRequest = { confirmSend = false },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.sms_unsubscribe_confirm_title)) },
            text = {
                LazyColumn(Modifier.heightIn(max = 330.dp), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    item("warning") {
                        Text(
                            stringResource(
                                R.string.sms_unsubscribe_confirm_text,
                                localizedNumber(bulk.selected.size), unsubscribeSimLabel(sim, state.sims),
                            ),
                        )
                    }
                    items(bulk.selected.values.toList(), key = { it.recipient }) { selection ->
                        Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                            UnsubscribeAddress(selection.address)
                            if (selection.mixedUse) MixedUseWarning()
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmSend = false
                    onAction(Unsubscribe.Start)
                }, enabled = canReview) { Text(stringResource(R.string.sms_unsubscribe_confirm_send)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmSend = false }) { Text(stringResource(R.string.sms_cancel_send)) }
            },
        )
    }

    if (confirmCancel) {
        AlertDialog(
            onDismissRequest = { confirmCancel = false },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.sms_unsubscribe_cancel_queue)) },
            text = { Text(stringResource(R.string.sms_unsubscribe_cancel_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmCancel = false
                    onAction(Unsubscribe.Change(UnsubscribeControl.Cancel))
                }, enabled = bulk.active && !bulk.busy) { Text(stringResource(R.string.sms_unsubscribe_cancel_queue)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmCancel = false }) { Text(stringResource(R.string.sms_scan_close)) }
            },
        )
    }
}

@Composable
private fun UnsubscribeSelectionSummary(state: BulkUnsubscribeUiState) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
        state.summary?.let { summary ->
            Text(stringResource(R.string.sms_unsubscribe_scanned_total, localizedNumber(summary.scanned)))
            Text(stringResource(R.string.sms_unsubscribe_matching_count, localizedNumber(summary.matching)))
            Text(stringResource(R.string.sms_unsubscribe_raw_senders, localizedNumber(summary.rawSenders)))
            if (state.sim != null) {
                val unique = state.counts.sumOf { it.total }
                Text(stringResource(R.string.sms_unsubscribe_unique_recipients, localizedNumber(unique)))
                Text(stringResource(R.string.sms_unsubscribe_eligible_recipients, localizedNumber(state.eligibleCount)))
                Text(stringResource(R.string.sms_unsubscribe_excluded_recipients, localizedNumber(unique - state.eligibleCount)))
                for (count in state.counts) {
                    val reason = when (count.kind) {
                        "individual" -> R.string.sms_unsubscribe_excluded_individual
                        "ambiguous" -> R.string.sms_unsubscribe_excluded_ambiguous
                        "no_reply" -> R.string.sms_unsubscribe_excluded_no_reply
                        "invalid" -> R.string.sms_unsubscribe_excluded_invalid
                        else -> null
                    }
                    if (reason != null) {
                        Text(stringResource(reason, localizedNumber(count.total)), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
        Text(stringResource(R.string.sms_unsubscribe_selected_total, localizedNumber(state.selected.size)))
    }
}

@Composable
private fun UnsubscribeSimPicker(state: BulkUnsubscribeUiState, sims: List<SmsSim>, select: (Int) -> Unit) {
    val choices = (sims.map(SmsSim::id) + state.reviewSims).distinct()
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, enabled = choices.isNotEmpty() && !state.busy) {
            val label = state.sim?.let { unsubscribeSimLabel(it, sims) } ?: stringResource(R.string.sms_unsubscribe_choose_sim)
            Text(label)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { id ->
                DropdownMenuItem(text = { Text(unsubscribeSimLabel(id, sims)) }, onClick = {
                    expanded = false
                    select(id)
                })
            }
        }
    }
}

@Composable
private fun unsubscribeSimLabel(id: Int, sims: List<SmsSim>): String {
    if (id == -1) return stringResource(R.string.sms_unsubscribe_unknown_sim)
    val sim = sims.firstOrNull { it.id == id }
        ?: return stringResource(R.string.sms_unsubscribe_inactive_sim, localizedNumber(id))
    val slot = localizedNumber(sim.slot + 1)
    return if (sim.name.isBlank()) stringResource(R.string.sms_sim_slot, slot)
    else stringResource(R.string.sms_sim_slot_carrier, slot, sim.name)
}

@Composable
private fun UnsubscribeProgressPanel(progress: UnsubscribeProgress, sims: List<SmsSim>) {
    val status = when (progress.status) {
        "running" -> R.string.sms_unsubscribe_running
        "paused" -> R.string.sms_unsubscribe_paused
        "stopped" -> R.string.sms_unsubscribe_stopped
        "cancelled" -> R.string.sms_unsubscribe_cancelled
        else -> R.string.sms_unsubscribe_complete
    }
    val reason = when (progress.stopReason) {
        "rate" -> R.string.sms_unsubscribe_stop_rate
        "premium" -> R.string.sms_unsubscribe_stop_premium
        "network" -> R.string.sms_unsubscribe_stop_network
        "access" -> R.string.sms_unsubscribe_stop_access
        "uncertain" -> R.string.sms_unsubscribe_stop_uncertain
        "verification" -> R.string.sms_unsubscribe_stop_verification
        else -> null
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
        Text(stringResource(status), style = MaterialTheme.typography.titleSmall)
        Text(unsubscribeSimLabel(progress.sim, sims))
        Text(stringResource(R.string.sms_unsubscribe_progress, localizedNumber(progress.finished), localizedNumber(progress.total)))
        if (progress.status == "running" || progress.status == "paused") {
            LinearProgressIndicator(progress = { progress.finished.toFloat() / progress.total }, modifier = Modifier.fillMaxWidth())
        }
        if (reason != null) Text(stringResource(reason), color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun UnsubscribeRecipientRow(
    row: UnsubscribeRecipient,
    checked: Boolean,
    enabled: Boolean,
    toggle: () -> Unit,
    inspect: () -> Unit,
) {
    val available = row.selectable
    val modifier = if (available) Modifier.toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = { toggle() })
    else Modifier
    Row(modifier.fillMaxWidth().heightIn(min = Space.touch), verticalAlignment = Alignment.CenterVertically) {
        if (available) Checkbox(checked, onCheckedChange = null, modifier = Modifier.padding(end = Space.small), enabled = enabled)
        Column(Modifier.weight(1f).padding(vertical = Space.tiny), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            UnsubscribeAddress(row.address)
            val source = row.sourceAddress
            if (source != null && row.recipient.startsWith("individual|")) {
                Text(stringResource(R.string.sms_unsubscribe_instruction_source), style = MaterialTheme.typography.bodySmall)
                UnsubscribeAddress(source)
            }
            val locale = LocalAppLocale.current
            val count = remember(locale, row.messageCount) { NumberFormat.getIntegerInstance(locale).format(row.messageCount) }
            Text(stringResource(R.string.sms_unsubscribe_matching_count, count), style = MaterialTheme.typography.bodySmall)
            if (row.mixedUse) MixedUseWarning()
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
            if (status != null) {
                val label = stringResource(status)
                val attemptDate = row.startedAt
                Text(
                    if (attemptDate == null) label
                    else stringResource(R.string.sms_unsubscribe_attempt, label, smsTime(attemptDate)),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            val confirmed = row.confirmedAt
            if (confirmed != null) {
                Text(stringResource(R.string.sms_unsubscribe_confirmed, smsTime(confirmed)), style = MaterialTheme.typography.bodySmall)
            }
            val issue = when (row.kind) {
                "individual" -> R.string.sms_unsubscribe_individual_required
                "ambiguous" -> R.string.sms_unsubscribe_ambiguous
                "alternative" -> R.string.sms_unsubscribe_alternative
                "no_reply" -> R.string.sms_unsubscribe_no_reply
                "invalid" -> R.string.sms_unsubscribe_invalid
                else -> null
            }
            if (issue != null) {
                Text(stringResource(issue), style = MaterialTheme.typography.bodySmall)
            }
            if (row.sourceId != null && (!available || row.state != null)) {
                TextButton(onClick = inspect) { Text(stringResource(R.string.sms_unsubscribe_inspect)) }
            }
        }
    }
}

@Composable
private fun UnsubscribeInspectionDialog(
    inspection: UnsubscribeInspection,
    sim: Int,
    sims: List<SmsSim>,
    canSend: Boolean,
    onAction: (SmsAction) -> Unit,
) {
    val row = inspection.row
    val close = { onAction(Unsubscribe.CloseInspection) }
    AlertDialog(
        onDismissRequest = close,
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(R.string.sms_unsubscribe_inspect_title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 350.dp), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                item("source") {
                    row.sourceAddress?.let {
                        Text(stringResource(R.string.sms_unsubscribe_instruction_source))
                        UnsubscribeAddress(it)
                    }
                    row.sourceDate?.let { Text(smsTime(it), style = MaterialTheme.typography.bodySmall) }
                }
                item("excerpt") {
                    val excerpt = inspection.excerpt
                    when {
                        inspection.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        excerpt != null -> Text(excerpt)
                        else -> Text(stringResource(R.string.sms_unsubscribe_excerpt_unavailable))
                    }
                }
                if (row.recipient.startsWith("individual|")) {
                    item("destination") {
                        Text(stringResource(R.string.sms_unsubscribe_instruction_destination))
                        UnsubscribeAddress(row.address)
                        if (row.mixedUse) MixedUseWarning()
                        if (row.individual) {
                            Text(stringResource(R.string.sms_unsubscribe_individual_warning, unsubscribeSimLabel(sim, sims)))
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (row.individual) {
                TextButton(
                    onClick = { onAction(Unsubscribe.ConfirmIndividual) },
                    enabled = canSend && !inspection.loading && inspection.excerpt != null,
                ) { Text(stringResource(R.string.sms_unsubscribe_confirm_send)) }
            }
        },
        dismissButton = { TextButton(onClick = close) { Text(stringResource(R.string.sms_scan_close)) } },
    )
}

@Composable
private fun MixedUseWarning() {
    Text(stringResource(R.string.sms_unsubscribe_mixed_use), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun UnsubscribeAddress(address: String) {
    val visible = remember(address) { address.filterNot { Character.getType(it) == Character.FORMAT.toInt() } }
    Text(visible, style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Ltr))
}
