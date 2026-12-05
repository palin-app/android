package org.persiansms.app.diagnostics.performance

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppSwitchIndicator
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.rememberSmsDateFormatter
import java.text.NumberFormat
import java.util.Date

@Composable
internal fun PerformanceSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val running by PerformanceRecorder.running.collectAsStateWithLifecycle()
    val mode by PerformanceRecorder.preferredMode.collectAsStateWithLifecycle()
    val armed by PerformanceRecorder.armed.collectAsStateWithLifecycle()
    val revision by PerformanceRecorder.revision.collectAsStateWithLifecycle()
    var recordings by remember { mutableStateOf(emptyList<PerfRecording>()) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<Int?>(null) }
    var pendingId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingTimestamp by rememberSaveable { mutableLongStateOf(0L) }
    var deleting by remember { mutableStateOf<PerfRecording?>(null) }
    val date = rememberSmsDateFormatter("yMMMdHm")

    fun perform(work: suspend () -> Unit) {
        if (busy) return
        busy = true
        notice = null
        scope.launch {
            try {
                work()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                pendingId = null
                notice = R.string.diagnostics_action_failed
            } finally {
                busy = false
            }
        }
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val id = pendingId
        pendingId = null
        if (uri != null && id != null) perform {
            PerformanceRecorder.export(context, PerfRecording(id, pendingTimestamp, false), uri)
            notice = R.string.perf_saved
        }
    }

    fun export(recording: PerfRecording) {
        pendingId = recording.id
        pendingTimestamp = recording.timestampMs
        save.launch(recording.zipName)
    }

    LaunchedEffect(context) { PerformanceRecorder.loadArmed(context) }
    LaunchedEffect(context, revision) { recordings = PerformanceRecorder.recordings(context) }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
        AppPanel {
            Column(Modifier.fillMaxWidth().padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                if (running) PerformanceStats()
                else Text(stringResource(R.string.perf_idle), style = MaterialTheme.typography.bodyMedium)
                TextButton(enabled = !busy && pendingId == null, onClick = {
                    perform {
                        if (running) PerformanceRecorder.stop()?.let(::export)
                        else PerformanceRecorder.start(context)
                    }
                }) {
                    Text(stringResource(if (running) R.string.perf_stop_export else R.string.perf_start))
                }
                if (running) TextButton(onClick = { PerformanceRecorder.event("manual_lag_marker") }) {
                    Text(stringResource(R.string.perf_marker))
                }
                InlineLoadingProgress(busy)
                notice?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
            }
        }
        AppPanel {
            Row(
                Modifier.fillMaxWidth().toggleable(
                    value = mode == PerfMode.Detailed,
                    enabled = !busy && !running,
                    role = Role.Switch,
                    onValueChange = { detailed ->
                        perform { PerformanceRecorder.setMode(context, if (detailed) PerfMode.Detailed else PerfMode.Lightweight) }
                    },
                ).padding(Space.medium),
                horizontalArrangement = Arrangement.spacedBy(Space.medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.perf_detailed), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                AppSwitchIndicator(mode == PerfMode.Detailed)
            }
        }
        AppPanel {
            Row(
                Modifier.fillMaxWidth().toggleable(armed, enabled = !busy, role = Role.Switch) {
                    perform { PerformanceRecorder.setArmed(context, it) }
                }.padding(Space.medium),
                horizontalArrangement = Arrangement.spacedBy(Space.medium),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(stringResource(R.string.perf_startup), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                AppSwitchIndicator(armed)
            }
        }
        Text(stringResource(R.string.perf_previous), style = MaterialTheme.typography.titleMedium)
        if (recordings.isEmpty()) Text(stringResource(R.string.perf_no_recordings), style = MaterialTheme.typography.bodyMedium)
        for (recording in recordings) {
            AppPanel {
                Column(Modifier.fillMaxWidth().padding(Space.medium)) {
                    Text(remember(date, recording.timestampMs) { date.format(Date(recording.timestampMs)) })
                    if (recording.partial) Text(stringResource(R.string.perf_partial), style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                        TextButton(enabled = !busy && pendingId == null, onClick = { perform { export(recording) } }) {
                            Text(stringResource(R.string.perf_export))
                        }
                        TextButton(enabled = !busy, onClick = { deleting = recording }) {
                            Text(stringResource(R.string.perf_delete))
                        }
                    }
                }
            }
        }
    }
    deleting?.let { recording ->
        AppAlertDialog(
            onDismissRequest = { deleting = null },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(R.string.perf_delete_prompt)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    perform { PerformanceRecorder.delete(context, recording) }
                }) { Text(stringResource(R.string.perf_delete), color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(android.R.string.cancel)) } },
        )
    }
}

@Composable
private fun PerformanceStats() {
    val values by PerformanceRecorder.live.collectAsStateWithLifecycle()
    val locale = LocalAppLocale.current
    val format = remember(locale) { NumberFormat.getNumberInstance(locale).apply { maximumFractionDigits = 1 } }
    val unavailable = stringResource(R.string.perf_unavailable)
    fun show(value: Number?): String = if (value == null) unavailable else format.format(value)
    Text(stringResource(R.string.perf_elapsed_frames, show(values.seconds), show(values.frames)))
    Text(stringResource(R.string.perf_render_stats, show(values.fps), show(values.cpu)))
    Text(stringResource(R.string.perf_frame_overruns, show(values.deadlineOverruns), show(values.estimatedOverruns)))
    Text(stringResource(R.string.perf_memory_stats, show(values.javaBytes?.div(1048576.0)), show(values.nativeBytes?.div(1048576.0))))
}

