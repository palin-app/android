package org.persiansms.app.feature.sms

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.persiansms.app.data.sms.UnsubscribeProgress
import org.persiansms.app.data.sms.UnsubscribeRecipient
import org.persiansms.app.data.sms.UnsubscribeRecipientCount
import org.persiansms.app.data.sms.UnsubscribeSelection
import org.persiansms.app.sms.BULK_UNSUBSCRIBE_PAGE
import org.persiansms.app.sms.BulkUnsubscribeRepository
import org.persiansms.app.sms.UnsubscribeControl
import org.persiansms.app.sms.UnsubscribeScanSummary

internal data class UnsubscribeInspection(
    val row: UnsubscribeRecipient,
    val excerpt: String? = null,
    val loading: Boolean = true,
)

internal data class BulkUnsubscribeUiState(
    val open: Boolean = false,
    val scanning: Boolean = false,
    val scanned: Boolean = false,
    val busy: Boolean = false,
    val error: Boolean = false,
    val progress: UnsubscribeProgress? = null,
    val summary: UnsubscribeScanSummary? = null,
    val counts: List<UnsubscribeRecipientCount> = emptyList(),
    val reviewSims: List<Int> = emptyList(),
    val sim: Int? = null,
    val rows: List<UnsubscribeRecipient>? = null,
    val hasNextPage: Boolean = false,
    val hasPreviousPage: Boolean = false,
    val selected: Map<String, UnsubscribeSelection> = emptyMap(),
    val inspection: UnsubscribeInspection? = null,
) {
    val eligibleCount: Int get() = counts.firstOrNull { it.kind == "bulk" }?.total ?: 0

    val active: Boolean get() = when (progress?.status) {
        "running", "paused", "stopped" -> true
        else -> false
    }
}

internal class BulkUnsubscribeUiModel(
    private val repository: BulkUnsubscribeRepository,
    private val scope: CoroutineScope,
) {
    private val mutableState = MutableStateFlow(BulkUnsubscribeUiState())
    val state = mutableState.asStateFlow()
    private val pages = mutableListOf("")
    private var observing: Job? = null
    private var reviewing: Job? = null
    private var counting: Job? = null
    private var inspecting: Job? = null

    fun onAction(action: SmsAction.Unsubscribe, defaultSim: Int?) {
        if (action != SmsAction.Unsubscribe.Open && !state.value.open) return
        when (action) {
            SmsAction.Unsubscribe.Open -> open(defaultSim)
            SmsAction.Unsubscribe.Close -> close()
            SmsAction.Unsubscribe.Scan -> scan()
            is SmsAction.Unsubscribe.SelectSim -> selectSim(action.id)
            is SmsAction.Unsubscribe.Toggle -> toggle(action.recipient)
            SmsAction.Unsubscribe.ToggleAll -> toggleAll()
            is SmsAction.Unsubscribe.Page -> page(action.next)
            is SmsAction.Unsubscribe.Inspect -> inspect(action.recipient)
            SmsAction.Unsubscribe.CloseInspection -> closeInspection()
            SmsAction.Unsubscribe.ConfirmIndividual -> startIndividual()
            SmsAction.Unsubscribe.Start -> start()
            is SmsAction.Unsubscribe.Change -> operation { repository.change(action.control) }
        }
    }

    private fun open(defaultSim: Int?) {
        if (state.value.open) return
        mutableState.update { it.copy(open = true, sim = it.sim ?: defaultSim, error = false) }
        observing = scope.launch {
            try {
                coroutineScope {
                    launch { repository.progress.collect { progress -> mutableState.update { it.copy(progress = progress) } } }
                    launch {
                        repository.reviewSims.collect { sims ->
                            mutableState.update { it.copy(reviewSims = sims) }
                        }
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = true) }
            }
        }
        if (state.value.busy && state.value.scanned) {
            observeCounts()
            observePage()
        } else {
            scan()
        }
    }

    private fun close() {
        observing?.cancel()
        reviewing?.cancel()
        counting?.cancel()
        closeInspection()
        mutableState.update { it.copy(open = false) }
    }

    private fun scan() {
        if (state.value.scanning || state.value.busy) return
        reviewing?.cancel()
        counting?.cancel()
        resetPages()
        mutableState.update {
            it.copy(scanning = true, scanned = false, error = false, summary = null, counts = emptyList(), selected = emptyMap())
        }
        scope.launch {
            try {
                val summary = repository.scan()
                mutableState.update { it.copy(scanned = true, summary = summary) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = true) }
            } finally {
                mutableState.update { it.copy(scanning = false) }
                if (state.value.open) {
                    if (state.value.scanned) observeCounts()
                    observePage()
                }
            }
        }
    }

    private fun selectSim(sim: Int) {
        if (state.value.sim == sim || state.value.busy) return
        resetPages()
        mutableState.update { it.copy(sim = sim, counts = emptyList(), selected = emptyMap()) }
        if (state.value.scanned) observeCounts()
        observePage()
    }

    private fun resetPages() {
        pages.clear()
        pages.add("")
        mutableState.update { it.copy(rows = null, hasPreviousPage = false, hasNextPage = false) }
    }

    private fun page(next: Boolean) {
        val current = state.value
        if (next) {
            if (!current.hasNextPage) return
            pages.add(current.rows?.lastOrNull()?.recipient ?: return)
        } else {
            if (pages.size <= 1) return
            pages.removeAt(pages.lastIndex)
        }
        observePage()
    }

    private fun observePage() {
        reviewing?.cancel()
        val current = state.value
        val sim = current.sim ?: return
        if (current.scanning) return
        val after = pages.last()
        val hasPrevious = pages.size > 1
        mutableState.update { it.copy(rows = null, hasPreviousPage = hasPrevious, hasNextPage = false) }
        reviewing = scope.launch {
            try {
                repository.review(sim, after).collect { rows ->
                    mutableState.update {
                        it.copy(rows = rows.take(BULK_UNSUBSCRIBE_PAGE), hasNextPage = rows.size > BULK_UNSUBSCRIBE_PAGE)
                    }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = true, rows = emptyList()) }
            }
        }
    }

    private fun observeCounts() {
        counting?.cancel()
        val sim = state.value.sim ?: return
        counting = scope.launch {
            try {
                repository.recipientCounts(sim).collect { counts ->
                    mutableState.update { it.copy(counts = counts) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = true) }
            }
        }
    }

    private fun toggle(recipient: String) {
        val current = state.value
        if (!canSelect(current)) return
        val row = current.rows?.firstOrNull { it.recipient == recipient && it.selectable } ?: return
        val selected = if (recipient in current.selected) current.selected - recipient
        else current.selected + (recipient to UnsubscribeSelection(recipient, row.address, row.mixedUse))
        mutableState.update { it.copy(selected = selected) }
    }

    private fun toggleAll() {
        val current = state.value
        val sim = current.sim ?: return
        if (!canSelect(current)) return
        if (current.eligibleCount > 0 && current.selected.size == current.eligibleCount) {
            mutableState.update { it.copy(selected = emptyMap()) }
            return
        }
        operation {
            val selection = repository.selectAll(sim)
            if (selection.refreshed != null) {
                resetPages()
                if (state.value.open) observePage()
            }
            mutableState.update {
                it.copy(summary = selection.refreshed ?: it.summary, selected = selection.recipients.associateBy { row -> row.recipient })
            }
            true
        }
    }

    private fun start() {
        val current = state.value
        val sim = current.sim ?: return
        if (!canSelect(current) || current.selected.isEmpty()) return
        operation {
            repository.start(sim, current.selected.mapValues { it.value.address }).also { started ->
                if (started) mutableState.update { it.copy(selected = emptyMap()) }
            }
        }
    }

    private fun inspect(recipient: String) {
        val current = state.value
        val row = current.rows?.firstOrNull { it.recipient == recipient && it.sourceId != null } ?: return
        closeInspection()
        mutableState.update { it.copy(inspection = UnsubscribeInspection(row)) }
        inspecting = scope.launch {
            val excerpt = try {
                repository.excerpt(row)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
            mutableState.update {
                it.copy(inspection = it.inspection?.takeIf { inspection -> inspection.row == row }
                    ?.copy(excerpt = excerpt, loading = false))
            }
        }
    }

    private fun closeInspection() {
        inspecting?.cancel()
        mutableState.update { it.copy(inspection = null) }
    }

    private fun startIndividual() {
        val current = state.value
        val sim = current.sim ?: return
        val inspection = current.inspection ?: return
        val row = inspection.row
        if (!canSelect(current) || !row.individual || inspection.loading || inspection.excerpt == null) return
        closeInspection()
        operation {
            repository.start(sim, mapOf(row.recipient to row.address), individual = row).also { started ->
                if (started) mutableState.update { it.copy(selected = emptyMap()) }
            }
        }
    }

    private fun operation(task: suspend () -> Boolean) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, error = false) }
        scope.launch {
            try {
                if (!task()) mutableState.update { it.copy(error = true) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = true) }
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    private fun canSelect(state: BulkUnsubscribeUiState) = state.scanned && !state.scanning && !state.active && !state.busy
}
