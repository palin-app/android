package org.persiansms.app.feature.settings

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.BuildConfig
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.AppSwitchIndicator
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.Space
import org.persiansms.app.diagnostics.DiagnosticCategory
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticEvent
import org.persiansms.app.diagnostics.DiagnosticFilter
import org.persiansms.app.diagnostics.DiagnosticFormat
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticPage
import org.persiansms.app.diagnostics.DiagnosticPeriod
import org.persiansms.app.diagnostics.DiagnosticSeverity
import org.persiansms.app.diagnostics.Diagnostics
import org.persiansms.app.feature.sms.rememberSmsDateFormatter
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.UnicodeTextField
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiagnosticsSettings(openPerformance: () -> Unit) {
    val context = LocalContext.current
    val store = remember(context) { Diagnostics.get(context) }
    val enabled by store.enabled.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var filter by remember { mutableStateOf(DiagnosticFilter()) }
    var index by remember { mutableIntStateOf(0) }
    var page by remember { mutableStateOf<DiagnosticPage?>(null) }
    var detail by remember { mutableStateOf<DiagnosticEvent?>(null) }
    var pendingExport by rememberSaveable { mutableStateOf<Bundle?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    var exportOptions by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var pendingEnabled by remember { mutableStateOf<Boolean?>(null) }
    var notice by remember { mutableStateOf<Int?>(null) }
    val colors = MaterialTheme.colorScheme
    val recording = pendingEnabled ?: enabled
    val clock = rememberSmsDateFormatter("yMMMdHm")

    fun perform(operation: suspend () -> Unit) {
        if (busy) return
        busy = true
        notice = null
        scope.launch {
            try {
                operation()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                notice = R.string.diagnostics_action_failed
            } finally {
                busy = false
            }
        }
    }

    fun updateFilter(value: DiagnosticFilter) {
        filter = value
        index = 0
    }

    fun receiveDestination(uri: android.net.Uri?, format: DiagnosticFormat) {
        val request = pendingExport
        pendingExport = null
        if (uri != null && request != null) perform {
            store.export(uri, format, request.toDiagnosticFilter())
            notice = R.string.diagnostics_exported
        }
    }
    val jsonExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        receiveDestination(it, DiagnosticFormat.JSON)
    }
    val textExport = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
        receiveDestination(it, DiagnosticFormat.TXT)
    }
    LaunchedEffect(filter, index) {
        delay(150)
        store.revision.collect {
            try {
                page = store.page(filter, index, 30)
                if (index > 0 && page?.events?.isEmpty() == true) index--
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                notice = R.string.diagnostics_action_failed
            }
            delay(350)
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        if (BuildConfig.DEBUG) {
            SettingsRow(R.string.perf_title, R.drawable.ic_flag, onClick = openPerformance)
        }
        AppPanel {
            Row(
                Modifier.fillMaxWidth().toggleable(recording, enabled = !busy, role = Role.Switch) { next ->
                    perform {
                        try {
                            pendingEnabled = next
                            store.setEnabled(next)
                        } finally {
                            pendingEnabled = null
                        }
                    }
                }.padding(Space.medium),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.medium),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                    Text(stringResource(R.string.diagnostics_enable), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(R.string.diagnostics_retention), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                AppSwitchIndicator(recording)
            }
        }
        UnicodeTextField(
            filter.query, { updateFilter(filter.copy(query = it.take(100))) },
            stringResource(R.string.diagnostics_search), modifier = Modifier.fillMaxWidth(), kind = InputKind.Search,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            DiagnosticFilterChip(
                stringResource(filter.component?.label() ?: R.string.diagnostics_all_components),
                filter.component != null, listOf<DiagnosticComponent?>(null) + DiagnosticComponent.entries,
                { stringResource(it?.label() ?: R.string.diagnostics_all_components) },
            ) { updateFilter(filter.copy(component = it)) }
            DiagnosticFilterChip(
                stringResource(filter.severity?.label() ?: R.string.diagnostics_all_severities),
                filter.severity != null, listOf<DiagnosticSeverity?>(null) + DiagnosticSeverity.entries,
                { stringResource(it?.label() ?: R.string.diagnostics_all_severities) },
            ) { updateFilter(filter.copy(severity = it)) }
            DiagnosticFilterChip(
                stringResource(filter.category?.label() ?: R.string.diagnostics_all_categories),
                filter.category != null, listOf<DiagnosticCategory?>(null) + DiagnosticCategory.entries,
                { stringResource(it?.label() ?: R.string.diagnostics_all_categories) },
            ) { updateFilter(filter.copy(category = it)) }
            DiagnosticFilterChip(
                stringResource(filter.period.label()), filter.period != DiagnosticPeriod.WEEK, DiagnosticPeriod.entries,
                { stringResource(it.label()) },
            ) { updateFilter(filter.copy(period = it)) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            Column {
                TextButton(onClick = { exportOptions = true }, enabled = !busy && page?.events?.isNotEmpty() == true) {
                    Text(stringResource(R.string.diagnostics_export_share))
                }
                AppDropdownMenu(exportOptions, onDismissRequest = { exportOptions = false }) {
                    for (format in DiagnosticFormat.entries) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.diagnostics_export_format, format.extension.uppercase(java.util.Locale.ROOT))) },
                            onClick = {
                                exportOptions = false
                                pendingExport = filter.toBundle()
                                try {
                                    val launcher = if (format == DiagnosticFormat.JSON) jsonExport else textExport
                                    launcher.launch("persiansms-diagnostics.${format.extension}")
                                } catch (_: RuntimeException) {
                                    pendingExport = null
                                    notice = R.string.diagnostics_action_failed
                                }
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.diagnostics_share_format, format.extension.uppercase(java.util.Locale.ROOT))) },
                            onClick = {
                                exportOptions = false
                                val snapshot = filter
                                perform {
                                    context.startActivity(Intent.createChooser(store.shareLogs(format, snapshot), null))
                                }
                            },
                        )
                    }
                }
            }
            TextButton(onClick = { confirmClear = true }, enabled = !busy) {
                Text(stringResource(R.string.diagnostics_clear))
            }
        }
        InlineLoadingProgress(busy || page == null && notice == null)
        notice?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
        page?.let { results ->
            if (results.events.isEmpty()) {
                Text(stringResource(R.string.diagnostics_empty), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            } else {
                AppPanel {
                    results.events.forEachIndexed { row, event ->
                        if (row > 0) AppPanelDivider()
                        val severity = stringResource(event.severity.label())
                        SettingsRow(
                            event.kind.label(), R.drawable.ic_thread_category,
                            stringResource(
                                R.string.diagnostics_row_context, severity, stringResource(event.component.label()),
                                clock.format(Date(event.timestamp)),
                            ),
                        ) { detail = event }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = { index-- }, enabled = index > 0) {
                        Text(stringResource(R.string.sms_unsubscribe_previous))
                    }
                    TextButton(onClick = { index++ }, enabled = results.hasNextPage) {
                        Text(stringResource(R.string.sms_unsubscribe_next))
                    }
                }
            }
        }
    }
    detail?.let { event ->
        val structured = remember(event) { event.json().toString(2) }
        AppAlertDialog(
            onDismissRequest = { detail = null },
            title = { Text(stringResource(event.kind.label())) },
            text = {
                SelectionContainer {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        Text(stringResource(
                            R.string.diagnostics_row_context, stringResource(event.severity.label()),
                            stringResource(event.component.label()), clock.format(Date(event.timestamp)),
                        ), style = MaterialTheme.typography.labelLarge)
                        Text(structured, style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { detail = null }) { Text(stringResource(R.string.sms_scan_close)) } },
        )
    }
    if (confirmClear) {
        AppAlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.diagnostics_clear)) },
            text = { Text(stringResource(R.string.diagnostics_clear_prompt)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmClear = false
                    perform {
                        store.clear()
                        index = 0
                    }
                }) { Text(stringResource(R.string.diagnostics_clear), color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.sms_cancel_send)) } },
        )
    }
}

private fun DiagnosticFilter.toBundle() = Bundle().apply {
    putString("query", query)
    putInt("severity", severity?.ordinal ?: -1)
    putInt("category", category?.ordinal ?: -1)
    putInt("period", period.ordinal)
    putInt("component", component?.ordinal ?: -1)
}

private fun Bundle.toDiagnosticFilter() = DiagnosticFilter(
    query = getString("query").orEmpty(),
    severity = DiagnosticSeverity.entries.getOrNull(getInt("severity", -1)),
    category = DiagnosticCategory.entries.getOrNull(getInt("category", -1)),
    period = DiagnosticPeriod.entries.getOrNull(getInt("period", -1)) ?: DiagnosticPeriod.WEEK,
    component = DiagnosticComponent.entries.getOrNull(getInt("component", -1)),
)

@Composable
private fun <T> DiagnosticFilterChip(
    text: String,
    selected: Boolean,
    options: List<T>,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column {
        FilterChip(selected = selected, onClick = { open = true }, label = { Text(text) })
        AppDropdownMenu(open, onDismissRequest = { open = false }) {
            for (option in options) {
                DropdownMenuItem(text = { Text(label(option)) }, onClick = {
                    open = false
                    onSelect(option)
                })
            }
        }
    }
}

@StringRes
private fun DiagnosticSeverity.label() = when (this) {
    DiagnosticSeverity.INFO -> R.string.diagnostics_info
    DiagnosticSeverity.WARNING -> R.string.diagnostics_warning
    DiagnosticSeverity.ERROR -> R.string.diagnostics_error
    DiagnosticSeverity.FATAL -> R.string.diagnostics_fatal
}

@StringRes
private fun DiagnosticCategory.label() = when (this) {
    DiagnosticCategory.APP -> R.string.diagnostics_app
    DiagnosticCategory.SMS -> R.string.diagnostics_sms
    DiagnosticCategory.DATABASE -> R.string.diagnostics_database
    DiagnosticCategory.PERMISSION -> R.string.sms_access_title
    DiagnosticCategory.CLASSIFIER -> R.string.diagnostics_classifier
    DiagnosticCategory.PERFORMANCE -> R.string.diagnostics_performance
    DiagnosticCategory.NOTIFICATIONS -> R.string.notification_settings_title
    DiagnosticCategory.QUEUES -> R.string.diagnostics_queue
    DiagnosticCategory.RECOVERY -> R.string.diagnostics_recovery
}

@StringRes
private fun DiagnosticComponent.label() = when (this) {
    DiagnosticComponent.APP -> R.string.diagnostics_app
    DiagnosticComponent.ACCESS -> R.string.sms_access_title
    DiagnosticComponent.DATABASE -> R.string.diagnostics_database
    DiagnosticComponent.TELEPHONY -> R.string.diagnostics_telephony
    DiagnosticComponent.TRANSPORT -> R.string.diagnostics_transport
    DiagnosticComponent.HISTORY -> R.string.diagnostics_history_progress
    DiagnosticComponent.CLASSIFIER -> R.string.diagnostics_classifier
    DiagnosticComponent.BACKUP -> R.string.sms_backup_title
    DiagnosticComponent.SETTINGS -> R.string.settings_title
    DiagnosticComponent.NOTIFICATIONS -> R.string.notification_settings_title
    DiagnosticComponent.ADAPTIVE -> R.string.sms_adaptive_title
    DiagnosticComponent.UNSUBSCRIBE -> R.string.diagnostics_queue
    DiagnosticComponent.RECOVERY -> R.string.diagnostics_recovery
}

@StringRes
private fun DiagnosticPeriod.label() = when (this) {
    DiagnosticPeriod.WEEK -> R.string.diagnostics_week
    DiagnosticPeriod.THREE_DAYS -> R.string.diagnostics_three_days
    DiagnosticPeriod.DAY -> R.string.diagnostics_day
}

@StringRes
private fun DiagnosticKind.label() = when (this) {
    DiagnosticKind.CRASH -> R.string.diagnostics_crash
    DiagnosticKind.ANR -> R.string.diagnostics_anr
    DiagnosticKind.APP_ERROR -> R.string.diagnostics_app_error
    DiagnosticKind.SMS_RECEIVE_FAILED -> R.string.diagnostics_receive_error
    DiagnosticKind.SMS_SEND_FAILED -> R.string.sms_send_error
    DiagnosticKind.SMS_DELIVERY_FAILED -> R.string.diagnostics_delivery_error
    DiagnosticKind.SMS_READ_FAILED -> R.string.sms_read_error
    DiagnosticKind.DATABASE_FAILED -> R.string.diagnostics_database_error
    DiagnosticKind.PERMISSION_DENIED -> R.string.sms_permission_denied
    DiagnosticKind.CLASSIFIER_DECISION -> R.string.diagnostics_classifier_decision
    DiagnosticKind.CLASSIFIER_FAILED -> R.string.diagnostics_classifier_failed
    DiagnosticKind.HISTORY_PROGRESS -> R.string.diagnostics_history_progress
    DiagnosticKind.SLOW_OPERATION -> R.string.diagnostics_slow
    DiagnosticKind.LIFECYCLE -> R.string.diagnostics_lifecycle
    DiagnosticKind.NAVIGATION -> R.string.diagnostics_navigation
    DiagnosticKind.SMS_OPERATION -> R.string.diagnostics_sms
    DiagnosticKind.DATABASE_OPERATION -> R.string.diagnostics_database
    DiagnosticKind.PERMISSION_RESULT -> R.string.sms_access_title
    DiagnosticKind.NOTIFICATION -> R.string.notification_settings_title
    DiagnosticKind.ADAPTIVE_OPERATION -> R.string.sms_adaptive_title
    DiagnosticKind.QUEUE_OPERATION -> R.string.diagnostics_queue
    DiagnosticKind.RECOVERY_OPERATION -> R.string.diagnostics_recovery
    DiagnosticKind.LOG_AGGREGATE -> R.string.diagnostics_buffer
}
