package org.persiansms.app.feature.sms.unsubscribe

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.CenterLastItem
import org.persiansms.app.design.EmptyState
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsAction.Unsubscribe
import org.persiansms.app.feature.sms.SmsPermission
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.feature.sms.title
import org.persiansms.app.sms.UnsubscribeApproval
import org.persiansms.app.sms.UnsubscribeControl

@Composable
internal fun BulkUnsubscribePanel(
    state: SmsUiState,
    enabled: Boolean,
    onClose: () -> Unit,
    onBackToTools: (() -> Unit)?,
    onAction: (SmsAction) -> Unit,
) {
    val bulk = state.unsubscribe
    val progress = bulk.progress
    val rows = bulk.rows.orEmpty()
    val showEmpty = bulk.rows?.isEmpty() == true && bulk.scanned && !bulk.scanning
    val canSelect = bulk.scanned && !bulk.scanning && !bulk.active && !bulk.busy && state.access.canSend
    val canReview = canSelect && bulk.selected.isNotEmpty()
    var reviewSelection by remember { mutableStateOf<List<UnsubscribeApproval>?>(null) }
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val list = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    val currentPanel = reviewSelection to bulk.inspection
    BackHandler(enabled && (reviewSelection != null || bulk.inspection != null)) {
        if (reviewSelection != null) reviewSelection = null
        else onAction(Unsubscribe.CloseInspection)
    }
    AnimatedPage(
        page = currentPanel,
        modifier = Modifier.fillMaxSize(),
        direction = { _, target -> if (target.first != null || target.second != null) 1 else -1 },
        contentKey = { (review, inspection) -> if (review != null) "review" else inspection?.row?.key ?: "list" },
    ) { (review, inspection) ->
        Column(Modifier.fillMaxSize()) {
            if (review != null) {
                UnsubscribeSendReview(
                    reviewed = review,
                    bulk = bulk,
                    canReview = canReview && enabled && reviewSelection == review,
                    back = { reviewSelection = null },
                    send = {
                        reviewSelection = null
                        onAction(Unsubscribe.Start(review))
                    },
                )
                return@Column
            }
            if (inspection != null) {
                key(inspection.row.key) {
                    UnsubscribeInspectionScreen(inspection, bulk, canSelect && enabled && bulk.inspection != null, onAction)
                }
                return@Column
            }
            SheetHeader(
                R.string.sms_unsubscribe_title,
                onClose = onClose,
                onBack = onBackToTools,
                enabled = enabled,
            )
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = list,
                contentPadding = PaddingValues(start = Space.medium, end = Space.medium, bottom = Space.medium),
                verticalArrangement = if (showEmpty) CenterLastItem(Space.small) else Arrangement.Top,
            ) {
                item("overview") {
                    Column(Modifier.padding(bottom = Space.small), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
                        Text(
                            stringResource(R.string.sms_unsubscribe_description),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (!state.access.sims) {
                            TextButton(onClick = { onAction(SmsAction.RequestPermission(SmsPermission.Sim)) }) {
                                Text(stringResource(R.string.sms_sim_access_request))
                            }
                        }
                        UnsubscribeSelectionSummary(bulk, state.access.read && !bulk.busy) { onAction(Unsubscribe.Scan) }
                        for (sim in bulk.activeSims.values.takeIf { bulk.scanned }.orEmpty()) {
                            Text(
                                stringResource(
                                    R.string.sms_unsubscribe_sim_recipient_count,
                                    unsubscribeSimLabel(sim.id, bulk.activeSims.values),
                                    localizedNumber(bulk.eligibleBySim[sim.id] ?: 0),
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (progress != null) {
                            UnsubscribeProgressPanel(
                                progress, canCancel = bulk.active && progress.status != "stopped" && !bulk.busy,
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
                items(bulk.assignmentSources.entries.toList(), key = { "assignment-${it.key}" }) { (source, count) ->
                    Box(Modifier.padding(bottom = Space.small)) {
                        UnsubscribeSimAssignment(source, count, bulk, canSelect) {
                            onAction(Unsubscribe.AssignSim(source, it))
                        }
                    }
                }
                item("recipients_header") {
                    if (!bulk.scanning && (bulk.scanned || rows.isNotEmpty())) {
                        Row(Modifier.fillMaxWidth().padding(bottom = Space.small), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.sms_unsubscribe_recipients),
                                modifier = Modifier.weight(1f).semantics { heading() },
                                style = MaterialTheme.typography.titleMedium,
                            )
                            if (bulk.recommended.isNotEmpty() || bulk.canClearSelection) {
                                TextButton(onClick = { onAction(Unsubscribe.ToggleAll) }, enabled = canSelect) {
                                    Text(stringResource(if (bulk.canClearSelection) R.string.sms_unsubscribe_clear_all else R.string.sms_unsubscribe_select_all))
                                }
                            }
                        }
                    }
                }
                if (!bulk.scanning && bulk.scanned && bulk.rows == null) {
                    item("loading", "loading") { InlineLoadingProgress(true) }
                }
                itemsIndexed(rows, key = { _, row -> "recipient-${row.sourceSim}-${row.recipient}" },
                    contentType = { _, _ -> "recipient" },
                ) { index, row ->
                    val destination = bulk.destinationFor(row)
                    UnsubscribeRecipientRow(
                        row, bulk,
                        checked = destination != null && destination in bulk.selected,
                        enabled = canSelect && destination != null && destination in bulk.available,
                        first = index == 0,
                        last = index == rows.lastIndex,
                        toggle = { onAction(Unsubscribe.Toggle(row.key)) },
                        inspect = { onAction(Unsubscribe.Inspect(row.key)) },
                    )
                }
                if (bulk.hasNextPage || bulk.hasPreviousPage) {
                    item("pages") {
                        Row(Modifier.fillMaxWidth().padding(top = Space.small), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton(onClick = {
                                onAction(Unsubscribe.Page(false))
                                scope.launch { list.scrollToItem(bulk.assignmentSources.size + 1) }
                            }, enabled = bulk.hasPreviousPage) {
                                Text(stringResource(R.string.sms_unsubscribe_previous))
                            }
                            TextButton(onClick = {
                                onAction(Unsubscribe.Page(true))
                                scope.launch { list.scrollToItem(bulk.assignmentSources.size + 1) }
                            }, enabled = bulk.hasNextPage) {
                                Text(stringResource(R.string.sms_unsubscribe_next))
                            }
                        }
                    }
                }
                if (showEmpty) {
                    item("empty", "empty") {
                        EmptyState(R.drawable.ic_bell, stringResource(R.string.sms_unsubscribe_empty))
                    }
                }
            }
            UnsubscribeSheetActions(
                state, canReview && enabled && reviewSelection == null && bulk.inspection == null, onAction,
                review = { reviewSelection = bulk.selected.values.toList() },
                cancel = { confirmCancel = true },
            )
        }
    }

    if (confirmCancel) {
        AppAlertDialog(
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
