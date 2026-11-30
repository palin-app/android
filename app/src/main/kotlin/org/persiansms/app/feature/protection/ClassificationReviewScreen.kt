package org.persiansms.app.feature.protection

import android.icu.text.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.paging.LoadState
import androidx.paging.PagingData
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import kotlinx.coroutines.flow.Flow
import org.persiansms.app.R
import org.persiansms.app.data.sms.smsPagingConfig
import org.persiansms.app.design.InputKind
import org.persiansms.app.design.LocalAppDateLocale
import org.persiansms.app.design.MessageEmptyState
import org.persiansms.app.design.PageHeading
import org.persiansms.app.design.Space
import org.persiansms.app.design.UnicodeTextField
import org.persiansms.app.feature.sms.ResetListOnChange
import org.persiansms.app.feature.sms.pagingBoundary
import org.persiansms.app.sms.Classification
import org.persiansms.app.sms.ClassificationConfidence
import org.persiansms.app.sms.FeedbackCorrection
import org.persiansms.app.sms.ReviewMessage
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ClassificationReviewScreen(
    state: ProtectionUiState,
    review: Flow<PagingData<ReviewMessage>>,
    onAction: (ProtectionAction) -> Unit,
) {
    val messages = review.collectAsLazyPagingItems()
    val list = rememberLazyListState()
    var pendingArchive by remember { mutableStateOf<Set<Long>?>(null) }
    ResetListOnChange(list, state.filter.toString())
    val locale = LocalAppDateLocale.current
    val dateFormatter = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, locale) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = list,
        verticalArrangement = Arrangement.spacedBy(Space.medium),
    ) {
        item("review-heading", "heading") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                TextButton(onClick = { onAction(ProtectionAction.CloseReview) }) {
                    Text(stringResource(R.string.protection_back))
                }
                PageHeading(stringResource(R.string.protection_open_review), stringResource(R.string.protection_review_description))
                UnicodeTextField(
                    value = state.filter.query,
                    onValueChange = { onAction(ProtectionAction.Search(it)) },
                    label = stringResource(R.string.sms_search),
                    modifier = Modifier.fillMaxWidth(),
                    kind = InputKind.Search,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    ReviewMenu(state.filter.category?.label ?: R.string.protection_all_categories) {
                        MenuChoice(R.string.protection_all_categories) { choose { onAction(ProtectionAction.Category(null)) } }
                        for (category in reviewCategories) {
                            MenuChoice(category.label) { choose { onAction(ProtectionAction.Category(category)) } }
                        }
                    }
                    ReviewMenu(state.filter.confidence?.label ?: R.string.protection_all_confidence) {
                        MenuChoice(R.string.protection_all_confidence) { choose { onAction(ProtectionAction.Confidence(null)) } }
                        for (confidence in ClassificationConfidence.entries) {
                            MenuChoice(confidence.label) { choose { onAction(ProtectionAction.Confidence(confidence)) } }
                        }
                    }
                    TextButton(onClick = {
                        onAction(ProtectionAction.Refresh)
                        messages.refresh()
                    }) {
                        Text(stringResource(R.string.protection_refresh))
                    }
                }
                if (messages.itemCount > 0 || state.selected.isNotEmpty()) {
                    SelectionControls(
                        state = state,
                        canSelect = messages.itemCount > 0,
                        onSelectPage = {
                            val rows = messages.itemSnapshotList.items
                            val firstId = list.layoutInfo.visibleItemsInfo.firstNotNullOfOrNull { it.key as? Long }
                            val start = rows.indexOfFirst { it.review.smsId == firstId }.coerceAtLeast(0)
                            val end = (start + smsPagingConfig.pageSize).coerceAtMost(rows.size)
                            val ids = rows.subList(start, end).mapTo(HashSet()) { it.review.smsId }
                            onAction(ProtectionAction.SelectPage(ids))
                        },
                        onAction = onAction,
                        onArchive = { pendingArchive = it },
                    )
                }
            }
        }
        if (messages.itemCount == 0 && messages.loadState.refresh is LoadState.Loading) {
            item("review-loading", "loading") {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            }
        } else if (messages.itemCount == 0 && messages.loadState.refresh is LoadState.Error) {
            item("review-retry", "retry") {
                TextButton(onClick = messages::retry) { Text(stringResource(R.string.sms_retry)) }
            }
        } else if (messages.itemCount == 0) {
            item("review-empty", "empty") {
                MessageEmptyState(
                    icon = R.drawable.ic_filter,
                    title = stringResource(R.string.protection_empty),
                    description = stringResource(R.string.protection_empty_description),
                )
            }
        }
        pagingBoundary(messages, newer = true)
        items(
            messages.itemCount,
            key = messages.itemKey { it.review.smsId },
            contentType = messages.itemContentType { "review-message" },
        ) { index ->
            val row = messages[index] ?: return@items
            val id = row.review.smsId
            ReviewCard(
                row = row,
                dateFormatter = dateFormatter,
                selected = id in state.selected,
                saving = state.saving,
                onSelect = { onAction(ProtectionAction.Select(id)) },
                onCorrect = { onAction(ProtectionAction.Correct(setOf(id), it)) },
                onArchive = { pendingArchive = setOf(id) },
            )
        }
        pagingBoundary(messages, newer = false)
    }

    pendingArchive?.let { ids ->
        AlertDialog(
            onDismissRequest = { pendingArchive = null },
            title = { Text(stringResource(R.string.protection_confirm_title)) },
            text = { Text(stringResource(R.string.protection_confirm_body, reviewNumber(ids.size))) },
            confirmButton = {
                TextButton(
                    enabled = !state.saving,
                    onClick = {
                        pendingArchive = null
                        onAction(ProtectionAction.ArchiveConfirmed(ids))
                    },
                ) { Text(stringResource(R.string.protection_archive)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingArchive = null }) { Text(stringResource(R.string.protection_dismiss)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionControls(
    state: ProtectionUiState,
    canSelect: Boolean,
    onSelectPage: () -> Unit,
    onAction: (ProtectionAction) -> Unit,
    onArchive: (Set<Long>) -> Unit,
) {
    if (state.selected.isNotEmpty()) {
        Text(stringResource(R.string.protection_selected, reviewNumber(state.selected.size)))
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        TextButton(
            enabled = !state.saving && canSelect,
            onClick = onSelectPage,
        ) { Text(stringResource(R.string.protection_select_page)) }
        if (state.selected.isNotEmpty()) {
            TextButton(enabled = !state.saving, onClick = { onAction(ProtectionAction.ClearSelection) }) {
                Text(stringResource(R.string.protection_clear_selection))
            }
            FeedbackMenu(
                enabled = !state.saving,
                allowArchive = true,
                onCorrect = { onAction(ProtectionAction.Correct(state.selected, it)) },
                onArchive = { onArchive(state.selected) },
            )
        }
    }
}

@Composable
private fun ReviewCard(
    row: ReviewMessage,
    dateFormatter: DateFormat,
    selected: Boolean,
    saving: Boolean,
    onSelect: () -> Unit,
    onCorrect: (FeedbackCorrection) -> Unit,
    onArchive: () -> Unit,
) {
    val sms = row.message
    val review = row.review
    val colors = MaterialTheme.colorScheme
    val date = remember(dateFormatter, sms.date) { dateFormatter.format(Date(sms.date)) }
    val reasons = remember(review.reasons) { review.reasonCodes() }
    val protection = remember(review.protection) { review.protectionSignals() }
    var expanded by remember { mutableStateOf(false) }
    var truncated by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
        shape = MaterialTheme.shapes.large,
    ) {
        Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            Row(
                modifier = Modifier.fillMaxWidth().toggleable(selected, enabled = !saving, role = Role.Checkbox) { onSelect() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.compact),
            ) {
                Checkbox(checked = selected, enabled = !saving, onCheckedChange = null)
                Column(Modifier.weight(1f)) {
                    Text(
                        sms.address.ifBlank { stringResource(R.string.protection_unknown_sender) },
                        style = MaterialTheme.typography.titleMedium.copy(
                            textDirection = if (sms.address.any(Char::isDigit) && !sms.address.any(Char::isLetter)) {
                                TextDirection.Ltr
                            } else {
                                MaterialTheme.typography.titleMedium.textDirection
                            },
                        ),
                    )
                    Text(date, style = MaterialTheme.typography.bodySmall)
                    Text(
                        stringResource(review.category.label),
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
            Text(
                sms.body,
                maxLines = if (expanded) Int.MAX_VALUE else 6,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { if (!expanded) truncated = it.hasVisualOverflow },
            )
            if (expanded || truncated) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(stringResource(if (expanded) R.string.protection_show_less else R.string.protection_show_full))
                }
            }
            if (protection.isNotEmpty()) {
                Text(
                    stringResource(R.string.protection_signal_warning),
                    color = colors.error,
                    style = MaterialTheme.typography.titleSmall,
                )
                for (signal in protection) Text(stringResource(signal.label), color = colors.error)
            }
            Text(
                stringResource(
                    R.string.protection_prediction, stringResource(review.prediction.label), stringResource(review.confidence.label),
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            for (reason in reasons) {
                Text(stringResource(reason.label), style = MaterialTheme.typography.bodySmall)
            }
            if (reasons.isEmpty()) {
                Text(stringResource(R.string.protection_no_reasons), style = MaterialTheme.typography.bodySmall)
            }
            Text(
                stringResource(if (review.reviewed) R.string.protection_reviewed_label else R.string.protection_unreviewed_label),
                style = MaterialTheme.typography.labelMedium,
            )
            if (review.archived) {
                Text(stringResource(R.string.protection_archived_label), style = MaterialTheme.typography.labelMedium)
            }
            FeedbackMenu(enabled = !saving, allowArchive = review.canArchive, onCorrect = onCorrect, onArchive = onArchive)
        }
    }
}

@Composable
private fun FeedbackMenu(
    enabled: Boolean,
    allowArchive: Boolean,
    onCorrect: (FeedbackCorrection) -> Unit,
    onArchive: () -> Unit,
) {
    ReviewMenu(R.string.protection_actions, enabled) {
        MenuChoice(R.string.protection_mark_spam) { choose { onCorrect(FeedbackCorrection(Classification.PROMOTION, true)) } }
        MenuChoice(R.string.protection_mark_not_spam) { choose { onCorrect(FeedbackCorrection(null, false)) } }
        if (allowArchive) MenuChoice(R.string.protection_archive) { choose(onArchive) }
        HorizontalDivider()
        Text(
            stringResource(R.string.protection_correct_category),
            modifier = Modifier.padding(horizontal = Space.medium, vertical = Space.small),
            style = MaterialTheme.typography.labelMedium,
        )
        for (category in reviewCategories) {
            MenuChoice(category.label) {
                choose {
                    val spam = when (category) {
                        Classification.PROMOTION -> true
                        Classification.UNKNOWN -> null
                        else -> false
                    }
                    onCorrect(FeedbackCorrection(category, spam))
                }
            }
        }
    }
}

private class MenuScope(private val close: () -> Unit) {
    fun choose(action: () -> Unit) {
        close()
        action()
    }
}

@Composable
private fun ReviewMenu(label: Int, enabled: Boolean = true, content: @Composable MenuScope.() -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(enabled = enabled, onClick = { open = true }) { Text(stringResource(label)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MenuScope { open = false }.content()
        }
    }
}

@Composable
private fun MenuChoice(label: Int, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = onClick)
}
