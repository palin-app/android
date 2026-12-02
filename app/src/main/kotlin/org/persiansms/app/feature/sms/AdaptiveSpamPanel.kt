package org.persiansms.app.feature.sms

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import org.persiansms.app.R
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.design.DestinationRow
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.Space
import org.persiansms.app.design.TonalIcon
import org.persiansms.app.sms.classification.ClassificationReason

@Composable
internal fun AdaptiveSpamPanel(
    state: AdaptiveSpamState?,
    ui: SmsUiState,
    showPatterns: Boolean,
    onManagePatterns: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val busy = ui.adaptiveSpamBusy
    var pendingRemoval by rememberSaveable { mutableStateOf<String?>(null) }
    val protectedContexts = remember(state?.rules) {
        state?.rules.orEmpty().filter { it.protects }.mapNotNull { it.contextKey }.toSet()
    }

    pendingRemoval?.let { fingerprint ->
        val reset = fingerprint.isEmpty()
        val title = if (reset) R.string.sms_adaptive_reset else R.string.sms_adaptive_remove
        AppAlertDialog(
            onDismissRequest = { pendingRemoval = null },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(title)) },
            text = { Text(stringResource(R.string.sms_adaptive_remove_description)) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    pendingRemoval = null
                    onAction(if (reset) SmsAction.Adaptive.Reset else SmsAction.Adaptive.RemoveRule(fingerprint))
                }) { Text(stringResource(title), color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) { Text(stringResource(R.string.sms_adaptive_cancel)) }
            },
        )
    }

    Column(Modifier.fillMaxWidth()) {
        if (busy) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = Space.gutter))
        }
        if (ui.adaptiveSpamActionFailed) {
            Text(
                stringResource(R.string.sms_adaptive_action_failed),
                Modifier.padding(horizontal = Space.gutter, vertical = Space.small)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                color = colors.error,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (state == null || ui.adaptiveSpamLoadFailed) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = Space.gutter),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Text(
                    stringResource(if (ui.adaptiveSpamLoadFailed) R.string.sms_adaptive_load_failed else R.string.sms_adaptive_loading),
                    color = if (ui.adaptiveSpamLoadFailed) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!ui.adaptiveSpamLoadFailed) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
            return@Column
        }
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, top = Space.small, bottom = Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            if (!showPatterns) {
                item("settings") {
                    SpamToolCard {
                        AdaptiveToggle(
                            stringResource(R.string.sms_adaptive_learning),
                            stringResource(R.string.sms_adaptive_learning_description),
                            state.learning, !busy,
                        ) { onAction(SmsAction.Adaptive.Learning(it)) }
                        HorizontalDivider(color = colors.outlineVariant)
                        AdaptiveToggle(
                            stringResource(R.string.sms_adaptive_history),
                            stringResource(R.string.sms_adaptive_history_description),
                            state.history, !busy,
                        ) { onAction(SmsAction.Adaptive.History(it)) }
                    }
                }
                item("statistics") {
                    val active = remember(state.rules, protectedContexts) {
                        state.rules.count { it.filters && it.contextKey?.let(protectedContexts::contains) != true }
                    }
                    SpamToolCard {
                        Text(
                            stringResource(R.string.sms_adaptive_overview),
                            Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        AdaptiveStats(state.rules.size, active, state.corrections, state.filtered)
                        if (state.canUndo) {
                            OutlinedButton(
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { onAction(SmsAction.Adaptive.Undo) },
                            ) { Text(stringResource(R.string.sms_adaptive_undo)) }
                        }
                    }
                }
                item("manage") {
                    Surface(shape = MaterialTheme.shapes.large, color = colors.surfaceContainer) {
                        DestinationRow(R.string.sms_adaptive_rules, null, R.drawable.ic_thread_category, onClick = onManagePatterns)
                    }
                }
            } else {
                if (state.rules.isEmpty()) {
                    item("empty") {
                        SpamToolCard {
                            TonalIcon(R.drawable.ic_thread_category)
                            Text(stringResource(R.string.sms_adaptive_empty), style = MaterialTheme.typography.titleMedium)
                            Text(
                                stringResource(R.string.sms_adaptive_empty_hint),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                itemsIndexed(state.rules, key = { _, rule -> rule.fingerprint }, contentType = { _, _ -> "pattern" }) { index, rule ->
                    val category = stringResource(adaptiveCategory(rule.reason))
                    val title = stringResource(R.string.sms_adaptive_pattern, localizedNumber(index + 1), category)
                    val status = when {
                        !rule.enabled -> R.string.sms_adaptive_disabled
                        rule.protects -> R.string.sms_adaptive_protecting
                        rule.filters && rule.contextKey?.let(protectedContexts::contains) == true ->
                            R.string.sms_adaptive_conflicting
                        rule.filters -> R.string.sms_adaptive_filtering
                        else -> R.string.sms_adaptive_no_evidence
                    }
                    SpamToolCard {
                        AdaptiveToggle(title, stringResource(status), rule.enabled, !busy) {
                            onAction(SmsAction.Adaptive.EnableRule(rule.fingerprint, it))
                        }
                        Text(
                            stringResource(R.string.sms_adaptive_evidence, localizedNumber(rule.positive), localizedNumber(rule.negative)),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        HorizontalDivider(color = colors.outlineVariant)
                        val remove = stringResource(R.string.sms_adaptive_remove_pattern, title)
                        TextButton(
                            enabled = !busy,
                            modifier = Modifier.semantics { contentDescription = remove },
                            onClick = { pendingRemoval = rule.fingerprint },
                        ) {
                            Text(stringResource(R.string.sms_adaptive_remove))
                        }
                    }
                }
                if (state.rules.isNotEmpty()) {
                    item("reset") {
                        OutlinedButton(
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { pendingRemoval = "" },
                        ) {
                            Text(
                                stringResource(R.string.sms_adaptive_reset),
                                color = if (busy) colors.onSurfaceVariant else colors.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@StringRes
private fun adaptiveCategory(reason: String): Int = when (reason) {
    ClassificationReason.PACKAGE_OFFER.name, ClassificationReason.RECURRING_SERVICE_OFFER.name,
    ClassificationReason.SUBSCRIPTION_OFFER.name -> R.string.sms_adaptive_category_plan
    ClassificationReason.FINANCING_OFFER.name, ClassificationReason.INVESTMENT_OFFER.name -> R.string.sms_adaptive_category_finance
    ClassificationReason.COMMERCIAL_LISTING.name, ClassificationReason.REGISTRATION_OFFER.name -> R.string.sms_adaptive_category_services
    ClassificationReason.EVENT_INVITATION.name, ClassificationReason.SURVEY_INVITATION.name,
    ClassificationReason.MEDIA_PROMOTION.name -> R.string.sms_adaptive_category_event
    else -> R.string.sms_adaptive_category_offer
}

@Composable
private fun AdaptiveStats(learned: Int, active: Int, corrections: Int, filtered: Int) {
    val colors = MaterialTheme.colorScheme
    val values = listOf(
        learned to R.string.sms_adaptive_patterns,
        active to R.string.sms_adaptive_active_patterns,
        corrections to R.string.sms_adaptive_corrections,
        filtered to R.string.sms_adaptive_filtered,
    )
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth.value / LocalDensity.current.fontScale >= 240f) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
            values.chunked(columns).forEach { entries ->
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    entries.forEach { (count, label) ->
                        Surface(
                            Modifier.weight(1f).fillMaxHeight(),
                            shape = MaterialTheme.shapes.medium,
                            color = colors.surfaceContainerHigh,
                        ) {
                            Column(Modifier.padding(Space.compact), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                                Text(localizedNumber(count), style = MaterialTheme.typography.titleLarge, color = colors.primary)
                                Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdaptiveToggle(title: String, description: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = Space.tiny),
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
