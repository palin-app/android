package org.persiansms.app.feature.sms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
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

@OptIn(ExperimentalMaterial3Api::class)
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
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val colors = MaterialTheme.colorScheme

    ModalBottomSheet(
        onDismissRequest = {},
        sheetState = sheet,
        sheetMaxWidth = Space.contentWidth,
        sheetGesturesEnabled = false,
        shape = RoundedCornerShape(topStart = Space.large, topEnd = Space.large),
        containerColor = colors.surfaceContainerLow,
        dragHandle = null,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false, shouldDismissOnClickOutside = false),
    ) {
        Column(Modifier.fillMaxWidth().fillMaxHeight(0.9f)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.compact),
                horizontalArrangement = Arrangement.spacedBy(Space.medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.sms_unsubscribe_title),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.headlineSmall,
                )
                FilledTonalIconButton(
                    onClick = {
                        scope.launch {
                            sheet.hide()
                            onAction(Unsubscribe.Close)
                        }
                    },
                    modifier = Modifier.size(Space.touch),
                ) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.sms_scan_close))
                }
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = list,
                contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = Space.medium),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                item("overview") {
                    Column(verticalArrangement = Arrangement.spacedBy(Space.medium)) {
                        Text(
                            stringResource(R.string.sms_unsubscribe_description),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        UnsubscribeSimPicker(bulk, state.sims) { onAction(Unsubscribe.SelectSim(it)) }
                        if (!state.access.sims) {
                            TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }) {
                                Text(stringResource(R.string.sms_sim_access_request))
                            }
                        }
                        UnsubscribeSelectionSummary(bulk, state.access.read && !bulk.busy) { onAction(Unsubscribe.Scan) }
                        if (progress != null) {
                            UnsubscribeProgressPanel(
                                progress, state.sims, canCancel = bulk.active && progress.status != "stopped" && !bulk.busy,
                                cancel = { confirmCancel = true },
                            )
                        }
                        if (!state.access.canSend) {
                            Text(stringResource(R.string.sms_unsubscribe_access), color = colors.onSurfaceVariant)
                        }
                        if (bulk.error) {
                            Text(stringResource(R.string.sms_unsubscribe_error), color = colors.error)
                        }
                    }
                }
                item("recipients_header") {
                    if (bulk.sim != null && !bulk.scanning) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.sms_unsubscribe_recipients),
                                modifier = Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (activeSim && bulk.eligibleCount > 0) {
                                val allSelected = bulk.selected.size == bulk.eligibleCount
                                TextButton(onClick = { onAction(Unsubscribe.ToggleAll) }, enabled = canSelect) {
                                    Text(stringResource(if (allSelected) R.string.sms_unsubscribe_clear_all else R.string.sms_unsubscribe_select_all))
                                }
                            }
                        }
                    }
                }
                if (!bulk.scanning && bulk.sim != null && bulk.rows == null) {
                    item("loading") {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                } else if (bulk.sim != null && rows.isEmpty() && bulk.scanned) {
                    item("empty") { Text(stringResource(R.string.sms_unsubscribe_empty), color = colors.onSurfaceVariant) }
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
                            TextButton(onClick = {
                                onAction(Unsubscribe.Page(false))
                                scope.launch { list.scrollToItem(1) }
                            }, enabled = bulk.hasPreviousPage) {
                                Text(stringResource(R.string.sms_unsubscribe_previous))
                            }
                            TextButton(onClick = {
                                onAction(Unsubscribe.Page(true))
                                scope.launch { list.scrollToItem(1) }
                            }, enabled = bulk.hasNextPage) {
                                Text(stringResource(R.string.sms_unsubscribe_next))
                            }
                        }
                    }
                }
            }
            UnsubscribeSheetActions(
                state, canReview, onAction,
                review = { confirmSend = true },
                cancel = { confirmCancel = true },
            )
        }
    }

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
private fun UnsubscribeSheetActions(
    state: SmsUiState,
    canReview: Boolean,
    onAction: (SmsAction) -> Unit,
    review: () -> Unit,
    cancel: () -> Unit,
) {
    val bulk = state.unsubscribe
    val progress = bulk.progress
    val palette = MaterialTheme.colorScheme
    HorizontalDivider(color = palette.outlineVariant)
    Surface(color = palette.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.compact),
            horizontalArrangement = Arrangement.spacedBy(Space.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
                Text(localizedNumber(bulk.selected.size), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.sms_unsubscribe_selected), style = MaterialTheme.typography.labelMedium)
            }
            val label = when (progress?.status) {
                "running" -> R.string.sms_scan_pause
                "paused" -> R.string.sms_scan_resume
                "stopped" -> R.string.sms_unsubscribe_cancel_queue
                else -> R.string.sms_unsubscribe_review
            }
            val enabled = when (progress?.status) {
                "running", "stopped" -> !bulk.busy
                "paused" -> !bulk.busy && state.access.canSend && state.sims.any { it.id == progress.sim }
                else -> canReview
            }
            Button(
                onClick = {
                    when (progress?.status) {
                        "running" -> onAction(Unsubscribe.Change(UnsubscribeControl.Pause))
                        "paused" -> onAction(Unsubscribe.Change(UnsubscribeControl.Resume))
                        "stopped" -> cancel()
                        else -> review()
                    }
                },
                enabled = enabled,
                modifier = Modifier.weight(2f).heightIn(min = Space.touch),
            ) {
                Text(stringResource(label))
            }
        }
    }
}

@Composable
private fun UnsubscribeSelectionSummary(state: BulkUnsubscribeUiState, canScan: Boolean, scan: () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val summary = state.summary
    val unique = state.counts.sumOf { it.total }
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (state.scanning) {
            Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
                Column(
                    Modifier.fillMaxWidth().padding(Space.medium),
                    verticalArrangement = Arrangement.spacedBy(Space.compact),
                ) {
                    Text(stringResource(R.string.sms_unsubscribe_scanning), style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        } else if (summary == null) {
            TextButton(onClick = scan, enabled = canScan) { Text(stringResource(R.string.sms_unsubscribe_scan)) }
        } else {
            if (state.sim != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    UnsubscribeMetric(
                        state.eligibleCount, R.string.sms_unsubscribe_eligible_short, Modifier.weight(1f), highlighted = true,
                    )
                    UnsubscribeMetric(unique - state.eligibleCount, R.string.sms_unsubscribe_excluded_short, Modifier.weight(1f))
                }
            }
            Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
                Column(Modifier.fillMaxWidth()) {
                    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch)) {
                        Text(
                            stringResource(if (expanded) R.string.sms_unsubscribe_hide_stats else R.string.sms_unsubscribe_show_stats),
                            modifier = Modifier.weight(1f).padding(start = Space.small),
                        )
                        Icon(
                            painterResource(R.drawable.ic_chevron_down),
                            contentDescription = null,
                            modifier = Modifier.rotate(if (expanded) 180f else 0f),
                        )
                    }
                    if (expanded) {
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = Space.medium).padding(bottom = Space.small),
                            verticalArrangement = Arrangement.spacedBy(Space.tiny),
                        ) {
                            Text(stringResource(R.string.sms_unsubscribe_scanned_total, localizedNumber(summary.scanned)))
                            Text(stringResource(R.string.sms_unsubscribe_matching_count, localizedNumber(summary.matching)))
                            Text(stringResource(R.string.sms_unsubscribe_raw_senders, localizedNumber(summary.rawSenders)))
                            if (state.sim != null) {
                                Text(stringResource(R.string.sms_unsubscribe_unique_recipients, localizedNumber(unique)))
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
                            TextButton(onClick = scan, enabled = canScan) { Text(stringResource(R.string.sms_unsubscribe_scan)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UnsubscribeMetric(count: Int, label: Int, modifier: Modifier, highlighted: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier,
        shape = MaterialTheme.shapes.large,
        color = if (highlighted) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (highlighted) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Column(Modifier.padding(Space.medium).semantics(mergeDescendants = true) {}) {
            Text(localizedNumber(count), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun UnsubscribeSimPicker(state: BulkUnsubscribeUiState, sims: List<SmsSim>, select: (Int) -> Unit) {
    val choices = (sims.map(SmsSim::id) + state.reviewSims).distinct()
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            enabled = choices.isNotEmpty() && !state.busy,
            shape = MaterialTheme.shapes.large,
            color = colors.surfaceContainer,
        ) {
            Row(
                Modifier.heightIn(min = Space.touch).padding(Space.compact),
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = colors.secondaryContainer,
                    contentColor = colors.onSecondaryContainer,
                ) {
                    Icon(painterResource(R.drawable.ic_sim_card), contentDescription = null, modifier = Modifier.padding(Space.small))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.sms_unsubscribe_choose_sim),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        state.sim?.let { unsubscribeSimLabel(it, sims) } ?: stringResource(R.string.sms_unsubscribe_no_sim_selected),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Icon(
                    painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    modifier = Modifier.rotate(if (expanded) 180f else 0f),
                )
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { id ->
                DropdownMenuItem(
                    text = { Text(unsubscribeSimLabel(id, sims)) },
                    onClick = {
                        expanded = false
                        select(id)
                    },
                    modifier = Modifier.semantics { selected = id == state.sim },
                    trailingIcon = {
                        if (id == state.sim) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                    },
                )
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
private fun UnsubscribeProgressPanel(progress: UnsubscribeProgress, sims: List<SmsSim>, canCancel: Boolean, cancel: () -> Unit) {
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
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Text(stringResource(status), style = MaterialTheme.typography.titleSmall)
            Text(unsubscribeSimLabel(progress.sim, sims), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.sms_unsubscribe_progress, localizedNumber(progress.finished), localizedNumber(progress.total)),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (progress.status == "running" || progress.status == "paused") {
                LinearProgressIndicator(progress = { progress.finished.toFloat() / progress.total }, modifier = Modifier.fillMaxWidth())
            }
            if (reason != null) Text(stringResource(reason), color = colors.error)
            if (progress.status == "running" || progress.status == "paused") {
                TextButton(onClick = cancel, enabled = canCancel) { Text(stringResource(R.string.sms_unsubscribe_cancel_queue)) }
            }
        }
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
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (checked) colors.secondaryContainer else colors.surfaceContainer,
        contentColor = if (checked) colors.onSecondaryContainer else colors.onSurface,
    ) {
        val available = row.selectable
        val modifier = if (available) Modifier.toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = { toggle() })
        else Modifier
        Row(
            modifier.fillMaxWidth().heightIn(min = Space.touch).padding(horizontal = Space.compact, vertical = Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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
    Text(visible, style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Ltr))
}
