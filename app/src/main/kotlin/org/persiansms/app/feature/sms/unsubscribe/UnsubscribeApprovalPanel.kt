package org.persiansms.app.feature.sms.unsubscribe

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProgressIndicatorDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.data.sms.UnsubscribeProgress
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.PageToolbar
import org.persiansms.app.design.Space
import org.persiansms.app.design.chevronMotion
import org.persiansms.app.design.primaryButtonColors
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsAction.Unsubscribe
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.SmsSimIdentity
import org.persiansms.app.sms.UnsubscribeApproval
import org.persiansms.app.sms.UnsubscribeControl

@Composable
internal fun UnsubscribeSendReview(
    reviewed: List<UnsubscribeApproval>,
    bulk: BulkUnsubscribeUiState,
    canReview: Boolean,
    back: () -> Unit,
    send: () -> Unit,
) {
    val groups = remember(reviewed) { reviewed.groupBy(UnsubscribeApproval::sim) }
    val selectionChanged = reviewed != bulk.selected.values.toList()
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize()) {
        PageToolbar(
            R.string.sms_unsubscribe_confirm_title, Modifier.padding(horizontal = Space.medium, vertical = Space.small),
            onBack = back,
        )
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Space.medium, vertical = Space.small),
            verticalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            item("summary", "summary") {
                AppPanel(color = colors.surfaceContainer) {
                    Column(
                        Modifier.fillMaxWidth().padding(Space.medium),
                        verticalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        Text(
                            stringResource(R.string.sms_unsubscribe_confirm_text, localizedNumber(reviewed.size)),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(stringResource(R.string.sms_unsubscribe_send_cost), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            for ((sim, approvals) in groups) {
                item("sim-${sim.id}", "sim") {
                    Row(
                        Modifier.fillMaxWidth().padding(top = Space.medium, bottom = Space.small)
                            .semantics(mergeDescendants = true) { heading() },
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(painterResource(R.drawable.ic_sim_card), contentDescription = null, modifier = Modifier.size(20.dp))
                        Text(
                            unsubscribeSimLabel(sim, bulk.activeSims.values),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            pluralStringResource(R.plurals.sms_unsubscribe_card_count, approvals.size, localizedNumber(approvals.size)),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                items(
                    approvals,
                    key = { "approval-${it.sim.id}-${it.selection.destinationKey}" },
                    contentType = { "recipient" },
                ) { approval ->
                    Surface(shape = MaterialTheme.shapes.small, color = colors.surfaceContainer) {
                        Box(Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.compact)) {
                            UnsubscribeAddress(approval.selection.address)
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = colors.outlineVariant)
        Surface(color = colors.surfaceContainer) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (selectionChanged) {
                    Text(
                        stringResource(R.string.sms_unsubscribe_review_changed),
                        color = colors.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    OutlinedButton(onClick = back, modifier = Modifier.weight(1f).heightIn(min = Space.touch)) {
                        Text(stringResource(R.string.sms_back))
                    }
                    Button(
                        onClick = send,
                        colors = primaryButtonColors(),
                        enabled = canReview && !selectionChanged,
                        modifier = Modifier.weight(2f).heightIn(min = Space.touch),
                    ) {
                        Text(stringResource(R.string.sms_unsubscribe_confirm_send))
                    }
                }
            }
        }
    }
}

@Composable
internal fun UnsubscribeSheetActions(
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
            Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.compact),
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
                "paused" -> !bulk.busy && state.access.canSend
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
                colors = primaryButtonColors(),
                modifier = Modifier.weight(2f).heightIn(min = Space.touch),
            ) {
                Text(stringResource(label))
            }
        }
    }
}

@Composable
internal fun UnsubscribeSimAssignment(
    source: Int,
    count: Int,
    state: BulkUnsubscribeUiState,
    enabled: Boolean,
    select: (Int?) -> Unit,
) {
    val sims = state.activeSims.values
    val assigned = state.assignments[source]
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth()) {
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled && sims.isNotEmpty(),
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
                        stringResource(
                            R.string.sms_unsubscribe_sim_assignment_count,
                            unsubscribeSimLabel(source, sims),
                            localizedNumber(count),
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                    Text(
                        assigned?.let { unsubscribeSimLabel(it, sims) } ?: stringResource(R.string.sms_unsubscribe_choose_sim),
                        style = MaterialTheme.typography.titleSmall,
                    )
                }
                Icon(
                    painterResource(R.drawable.ic_chevron_down),
                    contentDescription = null,
                    modifier = Modifier.chevronMotion(expanded),
                )
            }
        }
        AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (assigned != null) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.sms_unsubscribe_clear_sim)) },
                    onClick = {
                        expanded = false
                        select(null)
                    },
                )
            }
            sims.forEach { sim ->
                DropdownMenuItem(
                    text = { Text(unsubscribeSimLabel(sim.id, sims)) },
                    onClick = {
                        expanded = false
                        select(sim.id)
                    },
                    modifier = Modifier.semantics { selected = sim.identity == assigned },
                    trailingIcon = {
                        if (sim.identity == assigned) Icon(painterResource(R.drawable.ic_check), contentDescription = null)
                    },
                )
            }
        }
    }
}

@Composable
internal fun unsubscribeSimLabel(id: Int, sims: Collection<SmsSim>): String {
    if (id == -1) return stringResource(R.string.sms_unsubscribe_unknown_sim)
    val sim = sims.firstOrNull { it.id == id }
        ?: return stringResource(R.string.sms_unsubscribe_inactive_sim, localizedNumber(id))
    return unsubscribeSimLabel(sim.identity, sims)
}

@Composable
internal fun unsubscribeSimLabel(identity: SmsSimIdentity, sims: Collection<SmsSim>): String {
    val carrier = sims.firstOrNull { it.identity == identity }?.name.orEmpty()
    val slot = localizedNumber(identity.slot + 1)
    return if (carrier.isBlank()) stringResource(R.string.sms_sim_slot, slot)
    else stringResource(R.string.sms_sim_slot_carrier, slot, carrier)
}

@Composable
internal fun UnsubscribeProgressPanel(progress: UnsubscribeProgress, canCancel: Boolean, cancel: () -> Unit) {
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
        "sim_changed" -> R.string.sms_unsubscribe_stop_sim
        "uncertain" -> R.string.sms_unsubscribe_stop_uncertain
        "verification" -> R.string.sms_unsubscribe_stop_verification
        else -> null
    }
    val colors = MaterialTheme.colorScheme
    AppPanel(color = colors.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Text(stringResource(status), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.sms_unsubscribe_progress, localizedNumber(progress.finished), localizedNumber(progress.total)),
                style = MaterialTheme.typography.bodyMedium,
            )
            if (progress.status == "running" || progress.status == "paused") {
                val fraction = animateFloatAsState(
                    targetValue = progress.finished.toFloat() / progress.total.coerceAtLeast(1),
                    animationSpec = ProgressIndicatorDefaults.ProgressAnimationSpec,
                    label = "unsubscribe progress",
                )
                LinearProgressIndicator(progress = { fraction.value }, modifier = Modifier.fillMaxWidth())
            }
            if (reason != null) Text(stringResource(reason), color = colors.error)
            if (progress.status == "running" || progress.status == "paused") {
                TextButton(onClick = cancel, enabled = canCancel) { Text(stringResource(R.string.sms_unsubscribe_cancel_queue)) }
            }
        }
    }
}
