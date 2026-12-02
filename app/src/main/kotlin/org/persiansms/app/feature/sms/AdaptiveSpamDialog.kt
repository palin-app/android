package org.persiansms.app.feature.sms

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import org.persiansms.app.R
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.design.ExplicitDismissDialogProperties
import org.persiansms.app.design.Space
import org.persiansms.app.sms.classification.ClassificationReason

@Composable
internal fun AdaptiveSpamDialog(
    stateUpdates: Flow<AdaptiveSpamState?>,
    busy: Boolean,
    onDismiss: () -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val state = stateUpdates.collectAsStateWithLifecycle(initialValue = null).value ?: return
    var pendingRemoval by rememberSaveable { mutableStateOf<String?>(null) }
    val protectedContexts = remember(state.rules) {
        state.rules.filter { it.protects }.mapNotNull { it.contextKey }.toSet()
    }
    val removal = pendingRemoval
    if (removal != null) {
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            properties = ExplicitDismissDialogProperties,
            title = { Text(stringResource(if (removal.isEmpty()) R.string.sms_adaptive_reset else R.string.sms_adaptive_remove)) },
            text = { Text(stringResource(R.string.sms_adaptive_remove_description)) },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        pendingRemoval = null
                        onAction(if (removal.isEmpty()) SmsAction.Adaptive.Reset else SmsAction.Adaptive.RemoveRule(removal))
                    },
                ) { Text(stringResource(if (removal.isEmpty()) R.string.sms_adaptive_reset else R.string.sms_adaptive_remove)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) { Text(stringResource(R.string.sms_adaptive_cancel)) }
            },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = ExplicitDismissDialogProperties,
        title = { Text(stringResource(R.string.sms_adaptive_title)) },
        text = {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                item("settings") {
                    AdaptiveToggle(
                        stringResource(R.string.sms_adaptive_learning), stringResource(R.string.sms_adaptive_learning_description),
                        state.learning, !busy,
                    ) { onAction(SmsAction.Adaptive.Learning(it)) }
                    AdaptiveToggle(
                        stringResource(R.string.sms_adaptive_history), stringResource(R.string.sms_adaptive_history_description),
                        state.history, !busy,
                    ) { onAction(SmsAction.Adaptive.History(it)) }
                    HorizontalDivider()
                }
                item("statistics") {
                    Text(stringResource(R.string.sms_adaptive_patterns, localizedNumber(state.rules.size)))
                    val active = state.rules.count { it.filters && it.contextKey?.let(protectedContexts::contains) != true }
                    Text(stringResource(R.string.sms_adaptive_active_patterns, localizedNumber(active)))
                    Text(stringResource(R.string.sms_adaptive_corrections, localizedNumber(state.corrections)))
                    Text(stringResource(R.string.sms_adaptive_filtered, localizedNumber(state.filtered)))
                    TextButton(enabled = state.canUndo && !busy, onClick = { onAction(SmsAction.Adaptive.Undo) }) {
                        Text(stringResource(R.string.sms_adaptive_undo))
                    }
                }
                item("patterns") {
                    HorizontalDivider()
                    Text(
                        stringResource(R.string.sms_adaptive_rules),
                        modifier = Modifier.padding(top = Space.small).semantics { heading() },
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (state.rules.isEmpty()) Text(stringResource(R.string.sms_adaptive_empty))
                }
                items(state.rules, key = { it.fingerprint }, contentType = { "pattern" }) { rule ->
                    val category = stringResource(
                        when (rule.reason) {
                            ClassificationReason.PACKAGE_OFFER.name, ClassificationReason.RECURRING_SERVICE_OFFER.name,
                            ClassificationReason.SUBSCRIPTION_OFFER.name -> R.string.sms_adaptive_category_plan
                            ClassificationReason.FINANCING_OFFER.name, ClassificationReason.INVESTMENT_OFFER.name ->
                                R.string.sms_adaptive_category_finance
                            ClassificationReason.COMMERCIAL_LISTING.name, ClassificationReason.REGISTRATION_OFFER.name ->
                                R.string.sms_adaptive_category_services
                            ClassificationReason.EVENT_INVITATION.name, ClassificationReason.SURVEY_INVITATION.name,
                            ClassificationReason.MEDIA_PROMOTION.name -> R.string.sms_adaptive_category_event
                            else -> R.string.sms_adaptive_category_offer
                        },
                    )
                    val title = stringResource(R.string.sms_adaptive_pattern, category, rule.fingerprint.take(8))
                    val details = stringResource(
                        R.string.sms_adaptive_evidence, localizedNumber(rule.positive), localizedNumber(rule.negative),
                    )
                    val status = stringResource(
                        when {
                            !rule.enabled -> R.string.sms_adaptive_disabled
                            rule.protects -> R.string.sms_adaptive_protecting
                            rule.filters && rule.contextKey?.let(protectedContexts::contains) == true ->
                                R.string.sms_adaptive_conflicting
                            rule.filters -> R.string.sms_adaptive_filtering
                            else -> R.string.sms_adaptive_no_evidence
                        },
                    )
                    AdaptiveToggle(title, "$status\n$details", rule.enabled, !busy) {
                        onAction(SmsAction.Adaptive.EnableRule(rule.fingerprint, it))
                    }
                    val remove = stringResource(R.string.sms_adaptive_remove_pattern, title)
                    TextButton(
                        enabled = !busy,
                        modifier = Modifier.semantics { contentDescription = remove },
                        onClick = { pendingRemoval = rule.fingerprint },
                    ) { Text(stringResource(R.string.sms_adaptive_remove)) }
                    HorizontalDivider()
                }
                item("reset") {
                    TextButton(enabled = state.rules.isNotEmpty() && !busy, onClick = { pendingRemoval = "" }) {
                        Text(stringResource(R.string.sms_adaptive_reset))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sms_scan_close)) } },
    )
}

@Composable
private fun AdaptiveToggle(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = Space.small),
        horizontalArrangement = Arrangement.spacedBy(Space.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}
