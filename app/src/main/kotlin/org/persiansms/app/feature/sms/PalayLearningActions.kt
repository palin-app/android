package org.persiansms.app.feature.sms

import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.sms.PalayFeedbackEntry
import org.persiansms.app.sms.PalayTrainingPreview
import org.persiansms.app.sms.SmsServices

internal data class PalayHistoryUi(
    val entries: List<PalayFeedbackEntry> = emptyList(),
    val loading: Boolean = false,
    val complete: Boolean = false,
    val failed: Boolean = false,
)

internal data class PalayExportUi(
    val preview: PalayTrainingPreview? = null,
    val selected: Set<Long> = emptySet(),
    val busy: Boolean = true,
    val failed: Boolean = false,
)

internal class PalayLearningActions(
    private val services: SmsServices,
    private val state: MutableStateFlow<SmsUiState>,
    private val scope: CoroutineScope,
    private val alert: (Int) -> Unit,
) {
    private var historyJob: Job? = null

    fun setHistoryVisible(visible: Boolean) {
        historyJob?.cancel()
        state.update { it.copy(palayHistory = if (visible) PalayHistoryUi() else null) }
        if (visible) loadHistory()
    }

    fun reloadHistory() {
        if (state.value.palayHistory != null) setHistoryVisible(true)
    }

    fun loadHistory() {
        val existing = state.value.palayHistory ?: return
        if (existing.loading || existing.complete) return
        val repository = services.adaptiveSpam.palay ?: return
        state.update { it.copy(palayHistory = existing.copy(loading = true, failed = false)) }
        historyJob = scope.launch {
            try {
                val page = repository.history(existing.entries.lastOrNull()?.id ?: Long.MAX_VALUE)
                state.update { it.copy(palayHistory = existing.copy(entries = existing.entries + page, complete = page.isEmpty(), failed = false)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                state.update { it.copy(palayHistory = existing.copy(failed = true)) }
            }
        }
    }

    fun export(action: SmsAction.PalayExport) {
        when (action) {
            SmsAction.PalayExport.Open -> open()
            SmsAction.PalayExport.Close -> state.update { if (it.palayExport?.busy == true) it else it.copy(palayExport = null) }
            is SmsAction.PalayExport.Toggle -> state.update {
                val current = it.palayExport ?: return@update it
                if (current.busy) return@update it
                val selection = if (action.id in current.selected) current.selected - action.id else current.selected + action.id
                it.copy(palayExport = current.copy(selected = selection))
            }
            is SmsAction.PalayExport.Save -> runExport {
                services.palayTraining.save(action.destination, checkNotNull(it.preview), it.selected)
                alert(R.string.sms_palay_export_saved)
            }
            SmsAction.PalayExport.PickDestination, SmsAction.PalayExport.Share -> Unit
        }
    }

    fun share(onReady: (Uri) -> Unit) = runExport {
        onReady(services.palayTraining.share(checkNotNull(it.preview), it.selected))
    }

    private fun open() {
        if (state.value.palayExport?.busy == true) return
        state.update { it.copy(palayExport = PalayExportUi()) }
        scope.launch {
            try {
                val preview = services.palayTraining.preview()
                state.update { it.copy(palayExport = PalayExportUi(preview, preview.samples.map { sample -> sample.id }.toSet(), busy = false)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                state.update { it.copy(palayExport = PalayExportUi(busy = false, failed = true)) }
            }
        }
    }

    private fun runExport(action: suspend (PalayExportUi) -> Unit) {
        val current = state.value.palayExport ?: return
        if (current.busy || current.preview == null || current.selected.isEmpty()) return
        state.update { it.copy(palayExport = current.copy(busy = true, failed = false)) }
        scope.launch {
            try {
                action(current)
                state.update { it.copy(palayExport = null) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                state.update { it.copy(palayExport = current.copy(failed = true)) }
            }
        }
    }
}
