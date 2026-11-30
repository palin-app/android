package org.persiansms.app.feature.protection

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import org.persiansms.app.R
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.design.DetailRow
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.Space
import org.persiansms.app.sms.ReviewMessage
import java.text.NumberFormat

@Composable
internal fun ProtectionScreen(
    filteringActive: Boolean,
    canRead: Boolean,
    state: ProtectionUiState,
    review: Flow<PagingData<ReviewMessage>>,
    onAction: (ProtectionAction) -> Unit,
) {
    val snackbars = remember { SnackbarHostState() }
    val notice = when (val result = state.notice) {
        ReviewNotice.Error -> stringResource(R.string.protection_error)
        is ReviewNotice.Saved -> stringResource(R.string.protection_saved_count, reviewNumber(result.count))
        is ReviewNotice.Archived -> stringResource(
            R.string.protection_archived_count, reviewNumber(result.count), reviewNumber(result.requested),
        )
        null -> null
    }
    LaunchedEffect(state.notice) {
        if (notice != null) {
            snackbars.showSnackbar(notice, withDismissAction = true)
            onAction(ProtectionAction.DismissNotice)
        }
    }
    BackHandler(enabled = state.reviewOpen) { onAction(ProtectionAction.CloseReview) }
    Box(Modifier.fillMaxSize()) {
        if (canRead && state.reviewOpen) {
            ClassificationReviewScreen(state, review, onAction)
        } else {
            ProtectionDashboard(filteringActive, canRead, state, onAction)
        }
        SnackbarHost(snackbars, Modifier.align(Alignment.TopCenter))
    }
}

@Composable
private fun ProtectionDashboard(
    filteringActive: Boolean,
    canRead: Boolean,
    state: ProtectionUiState,
    onAction: (ProtectionAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.gutter)) {
        item {
            PageHeading(stringResource(R.string.protection_title), stringResource(R.string.protection_subtitle))
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = colors.surfaceContainerLow,
            ) {
                DetailRow(
                    icon = R.drawable.ic_shield,
                    title = stringResource(
                        if (filteringActive) R.string.protection_status_active else R.string.protection_status,
                    ),
                    description = stringResource(
                        if (filteringActive) R.string.protection_status_active_description else R.string.protection_status_description,
                    ),
                    modifier = Modifier.padding(Space.medium),
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                Text(stringResource(R.string.protection_scan_title), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.protection_scan_description))
                if (canRead) {
                    ScanControls(state, onAction)
                } else {
                    Text(stringResource(R.string.protection_scan_permission))
                }
            }
        }
        if (canRead) {
            item {
                Button(onClick = { onAction(ProtectionAction.OpenReview) }) {
                    Text(stringResource(R.string.protection_open_review))
                }
            }
            item { EvaluationSummary(state, onAction) }
        }
        item {
            DetailRow(
                icon = R.drawable.ic_filter,
                title = stringResource(R.string.protection_rules),
                description = stringResource(R.string.protection_rules_description),
            )
        }
        item {
            DetailRow(
                icon = R.drawable.ic_people,
                title = stringResource(R.string.protection_senders),
                description = stringResource(R.string.protection_senders_description),
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScanControls(state: ProtectionUiState, onAction: (ProtectionAction) -> Unit) {
    val scan = state.scan
    val scanned = state.totals?.sumOf { it.count }
    val total = state.incoming
    if (scanned != null && total != null) {
        Text(
            stringResource(
                R.string.protection_scan_counts, reviewNumber(scanned), reviewNumber((total - scanned).coerceAtLeast(0)),
            ),
        )
    }
    if (scan != null) {
        val label = when (scan.status) {
            ScanStatus.RUNNING -> R.string.protection_scan_running
            ScanStatus.PAUSED -> R.string.protection_scan_paused
            ScanStatus.CANCELLED -> R.string.protection_scan_cancelled
            ScanStatus.COMPLETE -> R.string.protection_scan_done
            ScanStatus.FAILED -> R.string.protection_scan_failed
        }
        Text(stringResource(label))
        if (scan.status == ScanStatus.RUNNING) {
            if (scanned != null && total != null && scanned < total) {
                LinearProgressIndicator(progress = { scanned.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        val seconds = scan.elapsedMillis / 1_000.0
        val rate = if (seconds > 0) reviewNumber(scan.processed / seconds) else stringResource(R.string.protection_rate_unavailable)
        Text(
            stringResource(R.string.protection_scan_performance, reviewNumber(seconds), rate),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        when (scan?.status) {
            ScanStatus.RUNNING -> Button(onClick = { onAction(ProtectionAction.Pause) }) {
                Text(stringResource(R.string.protection_pause))
            }
            else -> Button(onClick = { onAction(ProtectionAction.Start) }) {
                val title = when (scan?.status) {
                    ScanStatus.PAUSED, ScanStatus.FAILED -> R.string.protection_resume
                    ScanStatus.CANCELLED, ScanStatus.COMPLETE -> R.string.protection_scan_updates
                    else -> R.string.protection_start
                }
                Text(stringResource(title))
            }
        }
        if (scan?.status in listOf(ScanStatus.RUNNING, ScanStatus.PAUSED, ScanStatus.FAILED)) {
            TextButton(onClick = { onAction(ProtectionAction.Cancel) }) {
                Text(stringResource(R.string.protection_cancel_scan))
            }
        }
    }
}

@Composable
private fun EvaluationSummary(state: ProtectionUiState, onAction: (ProtectionAction) -> Unit) {
    val totals = state.totals
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            Text(stringResource(R.string.protection_evaluation), style = MaterialTheme.typography.titleLarge)
            if (totals == null) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    CircularProgressIndicator()
                    TextButton(onClick = { onAction(ProtectionAction.Refresh) }) {
                        Text(stringResource(R.string.protection_refresh))
                    }
                }
            } else {
                EvaluationRow(R.string.protection_reviewed, totals.sumOf { it.reviewed })
                EvaluationRow(R.string.protection_unreviewed, totals.sumOf { it.count - it.reviewed })
                EvaluationRow(R.string.protection_false_positives, totals.sumOf { it.falsePositives })
                EvaluationRow(R.string.protection_false_negatives, totals.sumOf { it.falseNegatives })
                Text(stringResource(R.string.protection_evaluation_description), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.protection_distribution), style = MaterialTheme.typography.titleMedium)
                val corrected = totals.groupingBy { it.category }.fold(0) { sum, row -> sum + row.count }
                val predicted = totals.groupingBy { it.predictionCategory }.fold(0) { sum, row -> sum + row.count }
                for (category in reviewCategories) {
                    EvaluationRow(
                        category.label,
                        stringResource(
                            R.string.protection_category_counts,
                            reviewNumber(corrected[category] ?: 0), reviewNumber(predicted[category] ?: 0),
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun EvaluationRow(label: Int, value: Int) = EvaluationRow(label, reviewNumber(value))

@Composable
private fun EvaluationRow(label: Int, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        Text(stringResource(label), Modifier.weight(1.25f))
        Text(value, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.End)
    }
}

@Composable
internal fun reviewNumber(value: Number): String {
    val locale = LocalAppLocale.current
    val format = remember(locale) {
        NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 }
    }
    return format.format(value)
}
