package org.persiansms.app.feature.protection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.persiansms.app.data.sms.CategoryTotal
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.sms.Classification
import org.persiansms.app.sms.ClassificationConfidence
import org.persiansms.app.sms.ClassificationRepository
import org.persiansms.app.sms.FeedbackCorrection
import org.persiansms.app.sms.ReviewFilter
import org.persiansms.app.sms.ReviewMessage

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
    val canRead: Boolean = false,
    val reviewOpen: Boolean = false,
    val filter: ReviewFilter = ReviewFilter(),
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
    data class Search(val value: String) : ProtectionAction
    data class Category(val value: Classification?) : ProtectionAction
    data class Confidence(val value: ClassificationConfidence?) : ProtectionAction
    data class Select(val id: Long) : ProtectionAction
    data class SelectPage(val ids: Set<Long>) : ProtectionAction
    data object ClearSelection : ProtectionAction
    data class Correct(val ids: Set<Long>, val correction: FeedbackCorrection) : ProtectionAction
    data class ArchiveConfirmed(val ids: Set<Long>) : ProtectionAction
    data object DismissNotice : ProtectionAction
}

internal class ProtectionViewModel(private val repository: ClassificationRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(ProtectionUiState())
    val state = mutableState.asStateFlow()
    private var watch: Job? = null
    private var reconciledCount: Int? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    val review = state.map { if (it.canRead && it.reviewOpen) it.filter else null }
        .distinctUntilChanged()
        .flatMapLatest { filter ->
            flow {
                if (filter == null) {
                    emit(PagingData.empty<ReviewMessage>())
                } else {
                    if (filter.query.isNotBlank()) delay(250)
                    emitAll(repository.review(filter))
                }
            }
        }.cachedIn(viewModelScope)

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
            }
            ProtectionAction.CloseReview -> {
                mutableState.update {
                    it.copy(reviewOpen = false, selected = emptySet(), notice = null)
                }
            }
            ProtectionAction.Refresh -> if (current.canRead && watch?.isActive != true) visibility(true)
            is ProtectionAction.Search -> changeFilter(current.filter.copy(query = action.value))
            is ProtectionAction.Category -> changeFilter(current.filter.copy(category = action.value))
            is ProtectionAction.Confidence -> changeFilter(current.filter.copy(confidence = action.value))
            is ProtectionAction.Select -> mutableState.update {
                it.copy(selected = if (action.id in it.selected) it.selected - action.id else it.selected + action.id)
            }
            is ProtectionAction.SelectPage -> mutableState.update {
                it.copy(selected = it.selected + action.ids)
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
        if (state.value.canRead == allowed && (!allowed || watch?.isActive == true)) return
        mutableState.update { it.copy(canRead = allowed) }
        if (!allowed) {
            watch?.cancel()
            mutableState.update {
                it.copy(incoming = null, totals = null, selected = emptySet())
            }
            return
        }
        watch = launchSafely {
            coroutineScope {
                launch {
                    repository.observeScan().collect { scan ->
                        mutableState.update { it.copy(scan = scan) }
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
                    repository.inboxChanges().conflate().collect {
                        val count = repository.incomingCount()
                        mutableState.update { it.copy(incoming = count) }
                        val previous = reconciledCount
                        if (previous == null || count < previous) repository.reconcileMissingMessages()
                        reconciledCount = count
                        delay(350)
                    }
                }
            }
        }
    }

    private fun changeFilter(filter: ReviewFilter) {
        if (state.value.filter == filter) return
        mutableState.update { it.copy(filter = filter, selected = emptySet()) }
    }

    private fun save(operation: suspend () -> ReviewNotice) {
        if (!state.value.canRead || state.value.saving) return
        mutableState.update { it.copy(saving = true) }
        launchSafely {
            try {
                val result = operation()
                mutableState.update { it.copy(notice = result, selected = emptySet()) }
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
