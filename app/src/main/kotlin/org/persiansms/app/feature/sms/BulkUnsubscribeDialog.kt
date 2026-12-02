package org.persiansms.app.feature.sms

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.CenterLastItem
import org.persiansms.app.design.EmptyState
import org.persiansms.app.data.sms.UnsubscribeProgress
import org.persiansms.app.data.sms.UnsubscribeRecipient
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.navigationMotion
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.SlidingSheet
import org.persiansms.app.design.Space
import org.persiansms.app.design.chevronMotion
import org.persiansms.app.feature.sms.SmsAction.Unsubscribe
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.SmsSimIdentity
import org.persiansms.app.sms.UnsubscribeApproval
import org.persiansms.app.sms.UnsubscribeControl
import org.persiansms.app.sms.UnsubscribeMessage
import org.persiansms.app.sms.UnsubscribeScanSummary
import java.text.NumberFormat
import java.util.Date

@Composable
internal fun BulkUnsubscribeDialog(state: SmsUiState, onAction: (SmsAction) -> Unit) {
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
    val forward = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val back: (() -> Unit)? = when {
        reviewSelection != null -> ({ reviewSelection = null })
        bulk.inspection != null -> ({ onAction(Unsubscribe.CloseInspection) })
        else -> null
    }
    SlidingSheet(
        onDismiss = { onAction(Unsubscribe.Close) },
        gesturesEnabled = false,
        dismissOnOutside = false,
        onBack = back,
    ) { enabled, dismissThen ->
        AnimatedContent(
            targetState = currentPanel,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.9f),
            transitionSpec = {
                val direction = if (targetState.first != null || targetState.second != null) forward else -forward
                navigationMotion(direction).using(null)
            },
            contentKey = { (review, inspection) -> if (review != null) "review" else inspection?.row?.key ?: "list" },
            label = "unsubscribe page",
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
                SheetHeader(R.string.sms_unsubscribe_title, onClose = { dismissThen {} }, enabled = enabled)
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = list,
                    contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = Space.medium),
                    verticalArrangement = if (showEmpty) CenterLastItem(Space.small) else Arrangement.spacedBy(Space.small),
                ) {
                    item("overview") {
                        Column(verticalArrangement = Arrangement.spacedBy(Space.medium)) {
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
                        UnsubscribeSimAssignment(source, count, bulk, canSelect) {
                            onAction(Unsubscribe.AssignSim(source, it))
                        }
                    }
                    item("recipients_header") {
                        if (!bulk.scanning && (bulk.scanned || rows.isNotEmpty())) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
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
                    items(rows, key = { "recipient-${it.sourceSim}-${it.recipient}" }, contentType = { "recipient" }) { row ->
                        val destination = bulk.destinationFor(row)
                        UnsubscribeRecipientRow(
                            row, bulk,
                            checked = destination != null && destination in bulk.selected,
                            enabled = canSelect && destination != null && destination in bulk.available,
                            toggle = { onAction(Unsubscribe.Toggle(row.key)) },
                            inspect = { onAction(Unsubscribe.Inspect(row.key)) },
                        )
                    }
                    if (bulk.hasNextPage || bulk.hasPreviousPage) {
                        item("pages") {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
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

@Composable
private fun UnsubscribeSendReview(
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
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.compact),
            horizontalArrangement = Arrangement.spacedBy(Space.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onClick = back, modifier = Modifier.size(Space.touch)) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.sms_back))
            }
            Text(
                stringResource(R.string.sms_unsubscribe_confirm_title),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = Space.gutter, vertical = Space.small),
            verticalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            item("summary", "summary") {
                Surface(shape = MaterialTheme.shapes.large, color = colors.secondaryContainer) {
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
                Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.small),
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
    val excluded = state.counts.sumOf { count ->
        if (count.kind != "bulk" || state.routeFor(count.sourceSim) == null) count.total else 0
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (state.scanning) {
            Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
                Column(
                    Modifier.fillMaxWidth().padding(Space.medium),
                    verticalArrangement = Arrangement.spacedBy(Space.compact),
                ) {
                    Text(stringResource(R.string.sms_unsubscribe_scanning), style = MaterialTheme.typography.bodyMedium)
                    InlineLoadingProgress(true, label = R.string.sms_unsubscribe_scanning)
                }
            }
        } else if (summary == null) {
            TextButton(onClick = scan, enabled = canScan) { Text(stringResource(R.string.sms_unsubscribe_scan)) }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                UnsubscribeMetric(
                    state.eligibleCount, R.string.sms_unsubscribe_eligible_short, Modifier.weight(1f), highlighted = true,
                )
                UnsubscribeMetric(excluded, R.string.sms_unsubscribe_excluded_short, Modifier.weight(1f))
            }
            Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
                Column(
                    Modifier.fillMaxWidth().animateContentSize(tween(AppMotion.layoutMillis, easing = AppMotion.standard)),
                ) {
                    val expansion = stringResource(
                        if (expanded) R.string.sms_unsubscribe_stats_expanded else R.string.sms_unsubscribe_stats_collapsed,
                    )
                    TextButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch)
                            .semantics { stateDescription = expansion },
                    ) {
                        Text(
                            stringResource(R.string.sms_unsubscribe_show_stats),
                            modifier = Modifier.weight(1f).padding(start = Space.small),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Icon(
                            painterResource(R.drawable.ic_chevron_down),
                            contentDescription = null,
                            modifier = Modifier.chevronMotion(expanded),
                        )
                    }
                    if (expanded) {
                        UnsubscribeScanDetails(summary, state, canScan, scan)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UnsubscribeScanDetails(
    summary: UnsubscribeScanSummary,
    state: BulkUnsubscribeUiState,
    canScan: Boolean,
    scan: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val reasons = remember(state.counts) {
        val totals = state.counts.groupingBy { it.kind }.fold(0) { total, row -> total + row.total }
        listOf(
            "individual" to R.string.sms_unsubscribe_excluded_individual,
            "ambiguous" to R.string.sms_unsubscribe_excluded_ambiguous,
            "no_reply" to R.string.sms_unsubscribe_excluded_no_reply,
            "invalid" to R.string.sms_unsubscribe_excluded_invalid,
        ).mapNotNull { (kind, label) -> totals[kind]?.let { label to it } }
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = Space.medium).padding(bottom = Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        val fontScale = LocalDensity.current.fontScale
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalArrangement = Arrangement.spacedBy(Space.small),
                maxItemsInEachRow = if (maxWidth >= 248.dp * fontScale) 2 else 1,
            ) {
                UnsubscribeMetric(summary.scanned, R.string.sms_unsubscribe_scanned_total, Modifier.weight(1f).fillMaxRowHeight())
                UnsubscribeMetric(summary.matching, R.string.sms_unsubscribe_matching_total, Modifier.weight(1f).fillMaxRowHeight())
            }
        }
        Row(
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(Space.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.sms_unsubscribe_raw_senders),
                modifier = Modifier.weight(1f),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Text(localizedNumber(summary.rawSenders), style = MaterialTheme.typography.titleMedium)
        }
        if (reasons.isNotEmpty()) {
            HorizontalDivider(color = colors.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                Text(
                    stringResource(R.string.sms_unsubscribe_exclusion_reasons),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.labelLarge,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    verticalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    for ((label, count) in reasons) {
                        Surface(
                            modifier = Modifier.semantics(mergeDescendants = true) {},
                            color = colors.surfaceContainerHighest,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Row(
                                Modifier.padding(horizontal = Space.small, vertical = Space.tiny),
                                horizontalArrangement = Arrangement.spacedBy(Space.small),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
                                Text(
                                    localizedNumber(count),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }
                }
            }
        }
        OutlinedButton(onClick = scan, enabled = canScan, modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch)) {
            Text(stringResource(R.string.sms_unsubscribe_rescan))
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
private fun UnsubscribeSimAssignment(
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
private fun unsubscribeSimLabel(id: Int, sims: Collection<SmsSim>): String {
    if (id == -1) return stringResource(R.string.sms_unsubscribe_unknown_sim)
    val sim = sims.firstOrNull { it.id == id }
        ?: return stringResource(R.string.sms_unsubscribe_inactive_sim, localizedNumber(id))
    return unsubscribeSimLabel(sim.identity, sims)
}

@Composable
private fun unsubscribeSimLabel(identity: SmsSimIdentity, sims: Collection<SmsSim>): String {
    val carrier = sims.firstOrNull { it.identity == identity }?.name.orEmpty()
    val slot = localizedNumber(identity.slot + 1)
    return if (carrier.isBlank()) stringResource(R.string.sms_sim_slot, slot)
    else stringResource(R.string.sms_sim_slot_carrier, slot, carrier)
}

@Composable
private fun UnsubscribeProgressPanel(progress: UnsubscribeProgress, canCancel: Boolean, cancel: () -> Unit) {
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
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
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

@Composable
private fun UnsubscribeRecipientRow(
    row: UnsubscribeRecipient,
    bulk: BulkUnsubscribeUiState,
    checked: Boolean,
    enabled: Boolean,
    toggle: () -> Unit,
    inspect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (checked) colors.secondaryContainer else colors.surfaceContainer,
        animationSpec = tween(AppMotion.feedbackMillis, easing = AppMotion.standard),
        label = "recipient selection",
    )
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = container,
        contentColor = if (checked) colors.onSecondaryContainer else colors.onSurface,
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
                    if (available) Checkbox(checked, onCheckedChange = null, enabled = enabled)
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        UnsubscribeAddress(row.address, style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        pluralStringResource(R.plurals.sms_unsubscribe_card_count, quantity, count),
                        color = colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelMedium,
                    )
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

@Composable
private fun UnsubscribeInspectionScreen(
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
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.compact),
            horizontalArrangement = Arrangement.spacedBy(Space.medium),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalIconButton(onClick = back, modifier = Modifier.size(Space.touch)) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.sms_back))
            }
            Text(
                stringResource(R.string.sms_unsubscribe_inspect_title),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        InlineLoadingProgress(inspection.loading, Modifier.padding(horizontal = Space.gutter))
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            state = list,
            contentPadding = PaddingValues(horizontal = Space.gutter, vertical = Space.compact),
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
                    Surface(shape = MaterialTheme.shapes.large, color = colors.secondaryContainer) {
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
                    Modifier.fillMaxWidth().padding(horizontal = Space.gutter, vertical = Space.small),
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
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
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
    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainerLowest) {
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

@Composable
private fun UnsubscribeTimestamp(timestamp: Long, style: TextStyle = MaterialTheme.typography.bodySmall) {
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
private fun UnsubscribeMessageBody(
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
private fun UnsubscribeAddress(address: String, style: TextStyle = MaterialTheme.typography.titleSmall) {
    val visible = remember(address) { address.filterNot { Character.getType(it) == Character.FORMAT.toInt() } }
    Text(visible, style = style.copy(textDirection = TextDirection.Ltr))
}
