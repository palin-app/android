package org.persiansms.app.feature.sms

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.persiansms.app.sms.PalinFeedbackEntry
import org.persiansms.app.sms.SmsServices

internal data class PalinHistoryUi(
    val entries: List<PalinFeedbackEntry> = emptyList(),
    val loading: Boolean = false,
    val complete: Boolean = false,
    val failed: Boolean = false,
)

internal class PalinLearningActions(
    private val services: SmsServices,
    private val state: MutableStateFlow<SmsUiState>,
    private val scope: CoroutineScope,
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
}
