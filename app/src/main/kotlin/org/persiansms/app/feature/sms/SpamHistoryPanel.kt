package org.persiansms.app.feature.sms

import android.icu.util.Calendar
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import org.persiansms.app.R
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.sms.HistoryScanProgress
import org.persiansms.app.design.Space
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.primaryButtonColors
import java.util.Date

@Composable
internal fun SpamHistoryScanCard(
    progress: HistoryScanProgress?,
    state: SmsUiState,
    onAction: (SmsAction) -> Unit,
    @StringRes startLabel: Int = R.string.sms_scan_apply,
    showSummary: Boolean = false,
) {
    val scan = progress?.scan
    val running = scan?.status == ScanStatus.RUNNING
    val control = when (scan?.status) {
        ScanStatus.RUNNING -> R.string.sms_scan_pause
        ScanStatus.PAUSED, ScanStatus.FAILED -> R.string.sms_scan_resume
        ScanStatus.COMPLETE -> R.string.sms_scan_again
        else -> startLabel
    }
    val status = scan?.status?.label()
    val colors = MaterialTheme.colorScheme
    SpamToolCard {
        Text(
            stringResource(R.string.sms_scan_description),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        if (scan != null && status != null) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Text(
                    stringResource(status),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleSmall,
                    color = if (scan.status == ScanStatus.FAILED) colors.error else colors.primary,
                )
                Text(
                    pluralStringResource(R.plurals.sms_scan_checked, scan.processed, localizedNumber(scan.processed)),
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (running) {
                    val minutes = progress?.remainingMinutes
                    Text(
                        when (minutes) {
                            null -> stringResource(R.string.sms_scan_estimating)
                            0 -> stringResource(R.string.sms_scan_less_than_a_minute)
                            else -> pluralStringResource(R.plurals.sms_scan_minutes_remaining, minutes, localizedNumber(minutes))
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
                scan.lastCompletedAt?.let { completedAt ->
                    Text(
                        lastScanLabel(completedAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                if (showSummary && scan.status == ScanStatus.COMPLETE) {
                    val added = scan.addedToSpam
                    Text(
                        if (added == null) stringResource(R.string.sms_scan_added_unavailable) else
                            pluralStringResource(R.plurals.sms_scan_added, added, localizedNumber(added)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    state.spamArchiveCount?.let { count ->
                        Text(
                            stringResource(R.string.sms_scan_archive_total, localizedNumber(count)),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        }
        InlineLoadingProgress(running || state.spamScanUpdating, label = R.string.sms_scan_running)
        if (state.spamScanCommandFailed) {
            Text(
                stringResource(R.string.sms_scan_command_failed),
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Button(
            modifier = Modifier.fillMaxWidth(),
            colors = primaryButtonColors(),
            enabled = state.access.read && !state.spamScanUpdating && !state.restoringSpamNotices,
            onClick = { onAction(if (running) SmsAction.PauseSpamHistory else SmsAction.ScanSpamHistory) },
        ) { Text(stringResource(control)) }
    }
}

@Composable
private fun lastScanLabel(completedAt: Long): String {
    val date = rememberSmsDateContext()
    val daysAgo = remember(completedAt, date) {
        val completionDay = Calendar.getInstance(date.zone).apply { timeInMillis = completedAt }
            .get(Calendar.JULIAN_DAY)
        (date.today - completionDay).coerceAtLeast(0)
    }
    if (daysAgo > 0) {
        return pluralStringResource(R.plurals.sms_scan_last_days_ago, daysAgo, localizedNumber(daysAgo))
    }
    val clock = rememberMessageClock(date.zone)
    val time = remember(completedAt, clock) { clock.format(Date(completedAt)) }
    return stringResource(R.string.sms_scan_last_today, time)
}

@Composable
internal fun SpamHistoryPanel(scanUpdates: Flow<HistoryScanProgress?>, state: SmsUiState, onAction: (SmsAction) -> Unit) {
    val scan = scanUpdates.collectAsStateWithLifecycle(initialValue = null)
    val running = remember(scan) { derivedStateOf { scan.value?.scan?.status == ScanStatus.RUNNING } }
    val colors = MaterialTheme.colorScheme
    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(start = Space.medium, end = Space.medium, bottom = Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.medium),
    ) {
        item("scan") { SpamHistoryScanCard(scan.value, state, onAction, showSummary = true) }
        item("restore") {
            SpamToolCard {
                Text(
                    stringResource(R.string.sms_restore_notices),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.sms_restore_notices_description),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                val count = state.restoredSpamNoticeCount
                val result = when {
                    state.restoringSpamNotices -> stringResource(R.string.sms_restore_notices_running)
                    state.restoreSpamNoticesFailed -> stringResource(R.string.sms_restore_notices_failed)
                    count == 0 -> stringResource(R.string.sms_restore_notices_empty)
                    count != null -> pluralStringResource(R.plurals.sms_restored_notices, count, localizedNumber(count))
                    else -> null
                }
                if (result != null) {
                    Text(
                        result,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.titleSmall,
                        color = if (state.restoreSpamNoticesFailed) colors.error else colors.primary,
                    )
                }
                InlineLoadingProgress(state.restoringSpamNotices)
                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !running.value && !state.spamScanUpdating && !state.restoringSpamNotices,
                    onClick = { onAction(SmsAction.RestoreSpamNotices) },
                ) { Text(stringResource(R.string.sms_restore_notices_action)) }
            }
        }
    }
}
