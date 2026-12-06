package org.persiansms.app.feature.sms.unsubscribe

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.Space
import org.persiansms.app.design.chevronMotion
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.sms.UnsubscribeScanSummary

@Composable
internal fun UnsubscribeSelectionSummary(state: BulkUnsubscribeUiState, canScan: Boolean, scan: () -> Unit) {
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
