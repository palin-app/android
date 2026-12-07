package org.persiansms.app.feature.sms

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.sms.PalinFeedbackEntry
import org.persiansms.app.sms.PalinTrainingPreview
import org.persiansms.app.sms.SmsServices

internal data class PalinHistoryUi(
    val entries: List<PalinFeedbackEntry> = emptyList(),
    val loading: Boolean = false,
    val complete: Boolean = false,
    val failed: Boolean = false,
)

internal data class PalinExportUi(
    val preview: PalinTrainingPreview? = null,
    val selected: Set<Long> = emptySet(),
    val busy: Boolean = true,
    val failed: Boolean = false,
)

internal class PalinLearningActions(
    private val services: SmsServices,
    private val state: MutableStateFlow<SmsUiState>,
    private val scope: CoroutineScope,
    private val alert: (Int) -> Unit,
) {
    private var historyJob: Job? = null

    fun setHistoryVisible(visible: Boolean) {
        historyJob?.cancel()
        state.update { it.copy(palinHistory = if (visible) PalinHistoryUi() else null) }
        if (visible) loadHistory()
    }

    fun reloadHistory() {
        if (state.value.palinHistory != null) setHistoryVisible(true)
    }

    fun loadHistory() {
        val existing = state.value.palinHistory ?: return
        if (existing.loading || existing.complete) return
        val repository = services.adaptiveSpam.palin ?: return
        state.update { it.copy(palinHistory = existing.copy(loading = true, failed = false)) }
        historyJob = scope.launch {
            try {
                val page = repository.history(existing.entries.lastOrNull()?.id ?: Long.MAX_VALUE)
                state.update { it.copy(palinHistory = existing.copy(entries = existing.entries + page, complete = page.isEmpty(), failed = false)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                state.update { it.copy(palinHistory = existing.copy(failed = true)) }
            }
        }
    }

    fun export(action: SmsAction.PalinExport) {
        when (action) {
            SmsAction.PalinExport.Open -> open()
            SmsAction.PalinExport.Close -> state.update { if (it.palinExport?.busy == true) it else it.copy(palinExport = null) }
            is SmsAction.PalinExport.Toggle -> state.update {
                val current = it.palinExport ?: return@update it
                if (current.busy) return@update it
                val selection = if (action.id in current.selected) current.selected - action.id else current.selected + action.id
                it.copy(palinExport = current.copy(selected = selection))
            }
            is SmsAction.PalinExport.Save -> runExport {
                services.palinTraining.save(action.destination, checkNotNull(it.preview), it.selected)
                alert(R.string.sms_palin_export_saved)
            }
            SmsAction.PalinExport.PickDestination, SmsAction.PalinExport.Share -> Unit
        }
    }

    fun share(onReady: (Uri) -> Unit) = runExport {
        onReady(services.palinTraining.share(checkNotNull(it.preview), it.selected))
    }

    private fun open() {
        if (state.value.palinExport?.busy == true) return
        state.update { it.copy(palinExport = PalinExportUi()) }
        scope.launch {
            try {
                val preview = services.palinTraining.preview()
                state.update { it.copy(palinExport = PalinExportUi(preview, preview.samples.map { sample -> sample.id }.toSet(), busy = false)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                state.update { it.copy(palinExport = PalinExportUi(busy = false, failed = true)) }
            }
        }
    }

    private fun runExport(action: suspend (PalinExportUi) -> Unit) {
        val current = state.value.palinExport ?: return
        if (current.busy || current.preview == null || current.selected.isEmpty()) return
        state.update { it.copy(palinExport = current.copy(busy = true, failed = false)) }
        scope.launch {
            try {
                action(current)
                state.update { it.copy(palinExport = null) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                state.update { it.copy(palinExport = current.copy(failed = true)) }
            }
        }
    }
}
