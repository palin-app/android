package org.persiansms.app.feature.protection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.persiansms.app.data.sms.CategoryTotal
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.sms.Classification
import org.persiansms.app.sms.ClassificationConfidence
import org.persiansms.app.sms.ClassificationRepository
import org.persiansms.app.sms.FeedbackCorrection
import org.persiansms.app.sms.ReviewCursor
import org.persiansms.app.sms.ReviewFilter
import org.persiansms.app.sms.ReviewPage

internal val reviewCategories = listOf(
    Classification.PROMOTION,
    Classification.AUTHENTICATION,
    Classification.FINANCIAL,
    Classification.ACCOUNT_SECURITY,
    Classification.SERVICE,
    Classification.MIXED_SERVICE_PROMOTION,
    Classification.PERSONAL,
    Classification.UNKNOWN,
)

internal data class ProtectionUiState(
    val scan: SmsScan? = null,
    val incoming: Int? = null,
    val totals: List<CategoryTotal>? = null,
    val reviewOpen: Boolean = false,
    val filter: ReviewFilter = ReviewFilter(),
    val page: ReviewPage = ReviewPage(emptyList()),
    val pageIndex: Int = 0,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val selected: Set<Long> = emptySet(),
    val notice: ReviewNotice? = null,
)

internal sealed interface ReviewNotice {
    data object Error : ReviewNotice
    data class Saved(val count: Int) : ReviewNotice
    data class Archived(val count: Int, val requested: Int) : ReviewNotice
}

internal sealed interface ProtectionAction {
    data class Visible(val canRead: Boolean) : ProtectionAction
    data object Start : ProtectionAction
    data object Pause : ProtectionAction
    data object Cancel : ProtectionAction
    data object OpenReview : ProtectionAction
    data object CloseReview : ProtectionAction
    data object Refresh : ProtectionAction
    data object Previous : ProtectionAction
    data object Next : ProtectionAction
    data class Search(val value: String) : ProtectionAction
    data class Category(val value: Classification?) : ProtectionAction
    data class Confidence(val value: ClassificationConfidence?) : ProtectionAction
    data class Select(val id: Long) : ProtectionAction
    data object SelectPage : ProtectionAction
    data object ClearSelection : ProtectionAction
    data class Correct(val ids: Set<Long>, val correction: FeedbackCorrection) : ProtectionAction
    data class ArchiveConfirmed(val ids: Set<Long>) : ProtectionAction
    data object DismissNotice : ProtectionAction
}

internal class ProtectionViewModel(private val repository: ClassificationRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(ProtectionUiState())
    val state = mutableState.asStateFlow()
    private var watch: Job? = null
    private var load: Job? = null
    private var canRead = false
    private val pageCursors = mutableListOf<ReviewCursor?>(null)

    fun resumeInterruptedScan() {
        launchSafely { repository.start(recoverOnly = true) }
    }

    fun onAction(action: ProtectionAction) {
        val current = state.value
        when (action) {
            is ProtectionAction.Visible -> visibility(action.canRead)
            ProtectionAction.Start -> launchSafely { repository.start() }
            ProtectionAction.Pause -> launchSafely { repository.stop(ScanStatus.PAUSED) }
            ProtectionAction.Cancel -> launchSafely { repository.stop(ScanStatus.CANCELLED) }
            ProtectionAction.OpenReview -> {
                mutableState.update { it.copy(reviewOpen = true, notice = null) }
                resetPages()
            }
            ProtectionAction.CloseReview -> {
                load?.cancel()
                mutableState.update {
                    it.copy(reviewOpen = false, page = ReviewPage(emptyList()), selected = emptySet(), notice = null)
                }
            }
            ProtectionAction.Refresh -> {
                if (canRead && watch?.isActive != true) visibility(true)
                else resetPages()
            }
            ProtectionAction.Previous -> if (current.pageIndex > 0 && !current.loading) {
                loadPage(current.pageIndex - 1)
            }
            ProtectionAction.Next -> if (!current.loading) {
                current.page.next?.let {
                    while (pageCursors.size > current.pageIndex + 1) pageCursors.removeAt(pageCursors.lastIndex)
                    pageCursors.add(it)
                    loadPage(current.pageIndex + 1)
                }
            }
            is ProtectionAction.Search -> changeFilter(current.filter.copy(query = action.value), debounce = true)
            is ProtectionAction.Category -> changeFilter(current.filter.copy(category = action.value))
            is ProtectionAction.Confidence -> changeFilter(current.filter.copy(confidence = action.value))
            is ProtectionAction.Select -> mutableState.update {
                it.copy(selected = if (action.id in it.selected) it.selected - action.id else it.selected + action.id)
            }
            ProtectionAction.SelectPage -> mutableState.update {
                it.copy(selected = it.selected + it.page.rows.map { row -> row.review.smsId })
            }
            ProtectionAction.ClearSelection -> mutableState.update { it.copy(selected = emptySet()) }
            is ProtectionAction.Correct -> save {
                ReviewNotice.Saved(repository.correct(action.ids, action.correction))
            }
            is ProtectionAction.ArchiveConfirmed -> save {
                ReviewNotice.Archived(repository.archiveConfirmed(action.ids), action.ids.size)
            }
            ProtectionAction.DismissNotice -> mutableState.update { it.copy(notice = null) }
        }
    }

    private fun visibility(allowed: Boolean) {
        if (canRead == allowed && (!allowed || watch?.isActive == true)) return
        canRead = allowed
        if (!allowed) {
            watch?.cancel()
            load?.cancel()
            mutableState.update {
                it.copy(incoming = null, totals = null, page = ReviewPage(emptyList()), selected = emptySet(), loading = false)
            }
            return
        }
        watch = launchSafely {
            coroutineScope {
                launch {
                    repository.observeScan().collect { scan ->
                        val previous = state.value.scan?.status
                        mutableState.update { it.copy(scan = scan) }
                        if (previous == ScanStatus.RUNNING && scan?.status != ScanStatus.RUNNING && state.value.reviewOpen) {
                            resetPages()
                        }
                    }
                }
                launch {
                    repository.evaluationChanges().conflate().collect {
                        val totals = repository.evaluation()
                        mutableState.update { it.copy(totals = totals) }
                        delay(350)
                    }
                }
                launch {
                    var previousCount: Int? = null
                    repository.inboxChanges().conflate().collect {
                        val count = repository.incomingCount()
                        val previous = previousCount
                        if (previous == null || count < previous) repository.reconcileMissingMessages()
                        previousCount = count
                        mutableState.update { it.copy(incoming = count) }
                        delay(350)
                    }
                }
            }
        }
        if (state.value.reviewOpen) resetPages()
    }

    private fun changeFilter(filter: ReviewFilter, debounce: Boolean = false) {
        if (state.value.filter == filter) return
        mutableState.update { it.copy(filter = filter, selected = emptySet()) }
        resetPages(debounce)
    }

    private fun resetPages(debounce: Boolean = false) {
        pageCursors.clear()
        pageCursors.add(null)
        loadPage(0, debounce)
    }

    private fun loadPage(index: Int, debounce: Boolean = false) {
        if (!state.value.reviewOpen || !canRead) return
        load?.cancel()
        val cursor = pageCursors[index]
        val filter = state.value.filter
        mutableState.update { it.copy(loading = true, page = ReviewPage(emptyList()), pageIndex = index) }
        load = launchSafely {
            try {
                if (debounce) delay(300)
                val page = repository.review(filter, cursor)
                mutableState.update { it.copy(page = page, loading = false) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                mutableState.update { it.copy(loading = false) }
                throw error
            }
        }
    }

    private fun save(operation: suspend () -> ReviewNotice) {
        if (!canRead || state.value.saving) return
        mutableState.update { it.copy(saving = true) }
        launchSafely {
            try {
                val result = operation()
                mutableState.update { it.copy(notice = result, selected = emptySet()) }
                resetPages()
            } finally {
                mutableState.update { it.copy(saving = false) }
            }
        }
    }

    private fun launchSafely(operation: suspend () -> Unit): Job = viewModelScope.launch {
        try {
            operation()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            mutableState.update { it.copy(notice = ReviewNotice.Error) }
        }
    }
}
