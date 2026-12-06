package org.persiansms.app.feature.sms.unsubscribe

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.key
import androidx.compose.ui.semantics.selected
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.persiansms.app.data.sms.UnsubscribeMatch
import org.persiansms.app.data.sms.UnsubscribeProgress
import org.persiansms.app.data.sms.UnsubscribeRecipient
import org.persiansms.app.data.sms.UnsubscribeRecipientCount
import org.persiansms.app.data.sms.UnsubscribeSelection
import org.persiansms.app.data.sms.UnsubscribeSource
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsAction.Unsubscribe
import org.persiansms.app.sms.BULK_UNSUBSCRIBE_PAGE
import org.persiansms.app.sms.BulkUnsubscribeRepository
import org.persiansms.app.sms.SmsKey
import org.persiansms.app.sms.SmsSim
import org.persiansms.app.sms.SmsSimIdentity
import org.persiansms.app.sms.UnsubscribeApproval
import org.persiansms.app.sms.UnsubscribeDestination
import org.persiansms.app.sms.UnsubscribeMessage
import org.persiansms.app.sms.UnsubscribeMessagePage
import org.persiansms.app.sms.UnsubscribeScanSummary
import org.persiansms.app.sms.verifiedSubscriptions

internal data class UnsubscribeInspection(
    val row: UnsubscribeRecipient,
    val target: SmsSimIdentity?,
    val history: UnsubscribeMessagePage? = null,
    val before: SmsKey? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
) {
    val canApprove: Boolean get() = !loading && before == null && history?.messages?.firstOrNull()?.let {
        it.id == row.sourceId && it.date == row.sourceDate
    } == true
}

internal data class BulkUnsubscribeUiState(
    val open: Boolean = false,
    val scanning: Boolean = false,
    val scanned: Boolean = false,
    val busy: Boolean = false,
    val error: Boolean = false,
    val progress: UnsubscribeProgress? = null,
    val summary: UnsubscribeScanSummary? = null,
    val counts: List<UnsubscribeRecipientCount> = emptyList(),
    val activeSims: Map<Int, SmsSim> = emptyMap(),
    val assignments: Map<Int, SmsSimIdentity> = emptyMap(),
    val assignmentSources: Map<Int, Int> = emptyMap(),
    val available: Map<UnsubscribeDestination, UnsubscribeApproval> = emptyMap(),
    val recommended: Set<UnsubscribeDestination> = emptySet(),
    val eligibleBySim: Map<Int, Int> = emptyMap(),
    val rows: List<UnsubscribeRecipient>? = null,
    val previews: Map<UnsubscribeMatch, UnsubscribeMessage>? = null,
    val previewsLoading: Boolean = false,
    val hasNextPage: Boolean = false,
    val hasPreviousPage: Boolean = false,
    val selected: Map<UnsubscribeDestination, UnsubscribeApproval> = emptyMap(),
    val inspection: UnsubscribeInspection? = null,
) {
    val eligibleCount: Int get() = available.size
    val canClearSelection: Boolean get() = selected.isNotEmpty() && selected.keys.containsAll(recommended)

    fun routeFor(source: Int): SmsSimIdentity? = activeSims[source]?.identity ?: assignments[source]

    fun destinationFor(row: UnsubscribeRecipient): UnsubscribeDestination? {
        val sim = routeFor(row.sourceSim) ?: return null
        return row.destinationKey?.let { UnsubscribeDestination(sim.id, it) }
    }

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
    private val startOfList = UnsubscribeSource(Int.MIN_VALUE, "")
    private val pages = mutableListOf(startOfList)
    private var messagePages = listOf<SmsKey?>(null)
    private var catalog = emptyList<UnsubscribeSelection>()
    private val selectionOverrides = mutableMapOf<UnsubscribeDestination, Boolean>()
    private var observing: Job? = null
    private var reviewing: Job? = null
    private var counting: Job? = null
    private var inspecting: Job? = null
    private var updatingCatalog: Job? = null
    private var refreshingHistory: Job? = null

    fun onAction(action: SmsAction.Unsubscribe) {
        if (action != SmsAction.Unsubscribe.Open && !state.value.open) return
        when (action) {
            SmsAction.Unsubscribe.Open -> open()
            SmsAction.Unsubscribe.Close -> close()
            SmsAction.Unsubscribe.Scan -> scan()
            is SmsAction.Unsubscribe.AssignSim -> assignSim(action.source, action.target)
            is SmsAction.Unsubscribe.Toggle -> toggle(action.recipient)
            SmsAction.Unsubscribe.ToggleAll -> toggleAll()
            is SmsAction.Unsubscribe.Page -> page(action.next)
            is SmsAction.Unsubscribe.Inspect -> inspect(action.recipient)
            is SmsAction.Unsubscribe.MessagePage -> messagePage(action.next)
            SmsAction.Unsubscribe.RetryInspection -> loadMessages(messagePages)
            SmsAction.Unsubscribe.CloseInspection -> closeInspection()
            SmsAction.Unsubscribe.ConfirmIndividual -> startIndividual()
            is SmsAction.Unsubscribe.Start -> start(action.reviewed)
            is SmsAction.Unsubscribe.Change -> operation { repository.change(action.control) }
        }
    }

    fun updateSims(sims: List<SmsSim>) {
        val active = sims.verifiedSubscriptions()
        mutableState.update { current ->
            if (current.activeSims == active) current else withRouting(current.copy(
                activeSims = active,
                assignments = current.assignments.filter { (source, target) ->
                    source !in active && active[target.id]?.identity == target
                },
            ))
        }
    }

    private fun open() {
        if (state.value.open) return
        selectionOverrides.clear()
        mutableState.update { withRouting(it.copy(open = true, assignments = emptyMap(), error = false)) }
        observing = scope.launch {
            try {
                repository.progress.collect { progress -> mutableState.update { it.copy(progress = progress) } }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = true) }
            }
        }
        if (state.value.busy && state.value.scanned) {
            observeCounts()
            observePage()
            observeHistory()
        } else {
            scope.launch {
                try {
                    val summary = repository.cachedSummary()
                    if (!state.value.open || state.value.scanning) return@launch
                    if (summary == null) {
                        scan()
                    } else {
                        catalog = repository.selectionCatalog()
                        if (!state.value.open || state.value.scanning) return@launch
                        mutableState.update { withRouting(it.copy(scanned = true, summary = summary)) }
                        observeCounts()
                        observePage()
                        observeHistory()
                    }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    mutableState.update { it.copy(error = true) }
                }
            }
        }
    }

    private fun close() {
        observing?.cancel()
        reviewing?.cancel()
        counting?.cancel()
        updatingCatalog?.cancel()
        refreshingHistory?.cancel()
        closeInspection()
        mutableState.update { it.copy(open = false, previews = null) }
    }

    private fun scan() {
        if (state.value.scanning || state.value.busy) return
        reviewing?.cancel()
        counting?.cancel()
        updatingCatalog?.cancel()
        refreshingHistory?.cancel()
        resetPages()
        catalog = emptyList()
        mutableState.update {
            withRouting(it.copy(scanning = true, scanned = false, error = false, summary = null, counts = emptyList(), selected = emptyMap()))
        }
        scope.launch {
            try {
                val summary = repository.scan()
                catalog = repository.selectionCatalog()
                mutableState.update { withRouting(it.copy(scanned = true, summary = summary)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = true) }
            } finally {
                mutableState.update { it.copy(scanning = false) }
                if (state.value.open && state.value.scanned) {
                    observeCounts()
                    observePage()
                    observeHistory()
                }
            }
        }
    }

    private fun observeHistory() {
        updatingCatalog?.cancel()
        refreshingHistory?.cancel()
        updatingCatalog = scope.launch {
            try {
                repository.catalogChanges.collect { latest ->
                    catalog = latest
                    mutableState.update(::withRouting)
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = true) }
            }
        }
        refreshingHistory = scope.launch {
            repository.historyChanges.collect { ids ->
                try {
                    val summary = repository.refreshHistory(ids)
                    mutableState.update { current -> current.copy(summary = summary) }
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    mutableState.update { current -> current.copy(error = true) }
                }
            }
        }
    }

    private fun assignSim(source: Int, target: Int?) {
        val current = state.value
        if (!canSelect(current) || source !in current.assignmentSources) return
        val assignments = if (target == null) current.assignments - source else {
            val identity = current.activeSims[target]?.identity ?: return
            current.assignments + (source to identity)
        }
        mutableState.update { withRouting(it.copy(assignments = assignments)) }
    }

    private fun withRouting(state: BulkUnsubscribeUiState): BulkUnsubscribeUiState {
        val available = buildMap {
            for (row in catalog) {
                if (row.kind != "bulk") continue
                val sim = state.routeFor(row.sourceSim) ?: continue
                val approval = UnsubscribeApproval(row, sim)
                if (approval.destination !in this || row.sourceSim == sim.id) put(approval.destination, approval)
            }
        }
        val recommended = available.values.asSequence()
            .filter { it.selection.recommended && it.selection.sourceSim == it.sim.id }
            .mapTo(mutableSetOf(), UnsubscribeApproval::destination)
        return state.copy(
            assignmentSources = catalog.asSequence().filter { it.sourceSim !in state.activeSims }
                .groupingBy { it.sourceSim }.eachCount(),
            available = available,
            recommended = recommended,
            eligibleBySim = available.keys.groupingBy { it.sim }.eachCount(),
            selected = available.filterKeys { selectionOverrides[it] ?: (it in recommended) },
        )
    }

    private fun resetPages() {
        pages.clear()
        pages.add(startOfList)
        mutableState.update { it.copy(rows = null, previews = null, hasPreviousPage = false, hasNextPage = false) }
    }

    private fun page(next: Boolean) {
        val current = state.value
        if (next) {
            if (!current.hasNextPage) return
            pages.add(current.rows?.lastOrNull()?.key ?: return)
        } else {
            if (pages.size <= 1) return
            pages.removeAt(pages.lastIndex)
        }
        observePage()
    }

    private fun observePage() {
        reviewing?.cancel()
        val current = state.value
        if (current.scanning) return
        val after = pages.last()
        val hasPrevious = pages.size > 1
        mutableState.update { it.copy(rows = null, previews = null, hasPreviousPage = hasPrevious, hasNextPage = false) }
        reviewing = scope.launch {
            var displayedMatches: List<UnsubscribeMatch>? = null
            try {
                repository.review(after).collect { rows ->
                    val displayed = rows.take(BULK_UNSUBSCRIBE_PAGE)
                    val matches = displayed.mapNotNull(UnsubscribeRecipient::latestMatch)
                    val previewsChanged = displayedMatches != matches
                    mutableState.update {
                        it.copy(
                            rows = displayed,
                            previewsLoading = previewsChanged,
                            hasNextPage = rows.size > BULK_UNSUBSCRIBE_PAGE,
                        )
                    }
                    if (previewsChanged) {
                        val previews = try {
                            repository.previews(matches)
                        } catch (error: Exception) {
                            if (error is CancellationException) throw error
                            emptyMap()
                        }
                        displayedMatches = matches
                        mutableState.update { it.copy(previews = previews, previewsLoading = false) }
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
        counting = scope.launch {
            try {
                repository.recipientCounts().collect { counts ->
                    mutableState.update { it.copy(counts = counts) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(error = true) }
            }
        }
    }

    private fun toggle(source: UnsubscribeSource) {
        val current = state.value
        if (!canSelect(current)) return
        val row = current.rows?.firstOrNull { it.key == source && it.selectable } ?: return
        val destination = current.destinationFor(row) ?: return
        val approval = current.available[destination] ?: return
        val selected = destination !in current.selected
        selectionOverrides[destination] = selected
        mutableState.update {
            it.copy(selected = if (selected) it.selected + (destination to approval) else it.selected - destination)
        }
    }

    private fun toggleAll() {
        val current = state.value
        if (!canSelect(current)) return
        if (current.canClearSelection) {
            clearSelection()
            return
        }
        if (current.recommended.isEmpty()) return
        operation {
            catalog = repository.selectionCatalog()
            val currentState = mutableState.value
            val routed = withRouting(currentState)
            for (destination in routed.recommended) {
                if (selectionOverrides[destination] == false) selectionOverrides.remove(destination)
            }
            mutableState.value = routed.copy(selected = routed.selected + routed.available.filterKeys { it in routed.recommended })
            true
        }
    }

    private fun clearSelection() {
        for (destination in state.value.available.keys) selectionOverrides[destination] = false
        mutableState.update { it.copy(selected = emptyMap()) }
    }

    private fun start(reviewed: List<UnsubscribeApproval>) {
        val current = state.value
        if (!canSelect(current) || reviewed.isEmpty() || current.selected.values.toList() != reviewed) return
        operation {
            repository.start(reviewed).also { started ->
                if (started) clearSelection()
            }
        }
    }

    private fun inspect(source: UnsubscribeSource) {
        val current = state.value
        val row = current.rows?.firstOrNull { it.key == source && it.sourceId != null } ?: return
        closeInspection()
        mutableState.update { it.copy(inspection = UnsubscribeInspection(row, current.routeFor(row.sourceSim))) }
        loadMessages(messagePages)
    }

    private fun messagePage(next: Boolean) {
        val inspection = state.value.inspection ?: return
        val cursors = if (next) {
            messagePages + (inspection.history?.next ?: return)
        } else {
            if (messagePages.size <= 1) return
            messagePages.dropLast(1)
        }
        loadMessages(cursors)
    }

    private fun loadMessages(cursors: List<SmsKey?>) {
        val inspection = state.value.inspection ?: return
        if (inspection.loading) return
        val before = cursors.last()
        mutableState.update { it.copy(inspection = inspection.copy(loading = true, failed = false)) }
        inspecting = scope.launch {
            try {
                val history = repository.messageHistory(inspection.row.key, before)
                messagePages = cursors
                mutableState.update {
                    it.copy(inspection = inspection.copy(history = history, before = before))
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(inspection = inspection.copy(failed = true)) }
            }
        }
    }

    private fun closeInspection() {
        inspecting?.cancel()
        messagePages = listOf(null)
        mutableState.update { it.copy(inspection = null) }
    }

    private fun startIndividual() {
        val current = state.value
        val inspection = current.inspection ?: return
        val row = inspection.row
        val sim = inspection.target ?: return
        val selection = row.selection() ?: return
        if (!canSelect(current) || !row.individual || !inspection.canApprove) return
        if (current.routeFor(row.sourceSim) != sim) return
        closeInspection()
        operation {
            repository.start(listOf(UnsubscribeApproval(selection, sim)), individual = row).also { started ->
                if (started) clearSelection()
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
