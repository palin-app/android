package org.persiansms.app.feature.sms

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import org.persiansms.app.R
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.design.DestinationRow
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.Space

internal enum class SpamToolsPage(@StringRes val title: Int, val parent: SpamToolsPage? = null) {
    Menu(R.string.sms_spam_tools),
    History(R.string.sms_scan_title, Menu),
    Adaptive(R.string.sms_adaptive_title, Menu),
    Patterns(R.string.sms_adaptive_rules, Adaptive),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpamToolsSheet(
    page: SpamToolsPage,
    state: SmsUiState,
    scanUpdates: Flow<SmsScan?>,
    adaptiveUpdates: Flow<AdaptiveSpamState?>,
    onNavigate: (SpamToolsPage?) -> Unit,
    onAction: (SmsAction) -> Unit,
) {
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val scope = rememberCoroutineScope()
    val pageState = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme
    var closing by remember { mutableStateOf(false) }
    fun close(afterClose: (() -> Unit)? = null) {
        if (closing) return
        closing = true
        scope.launch {
            sheet.hide()
            onNavigate(null)
            afterClose?.invoke()
        }
    }

    ModalBottomSheet(
        onDismissRequest = { onNavigate(null) },
        sheetState = sheet,
        sheetMaxWidth = Space.contentWidth,
        shape = RoundedCornerShape(topStart = Space.large, topEnd = Space.large),
        containerColor = colors.surfaceContainerLow,
        dragHandle = null,
        sheetGesturesEnabled = false,
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = false),
    ) {
        BackHandler {
            if (page.parent == null) close() else if (!closing) onNavigate(page.parent)
        }
        val height = if (page == SpamToolsPage.Menu) Modifier else Modifier.fillMaxHeight(0.9f)
        Column(height.fillMaxWidth()) {
            SheetHeader(
                page.title,
                onClose = { close() },
                onBack = page.parent?.let { parent -> { onNavigate(parent) } },
                enabled = !closing,
            )
            pageState.SaveableStateProvider(page.name) {
                when (page) {
                    SpamToolsPage.Menu -> SpamToolsMenu(
                        state.spamByMessage,
                        showHistory = { onNavigate(SpamToolsPage.History) },
                        showAdaptive = { onNavigate(SpamToolsPage.Adaptive) },
                        showUnsubscribe = { close { onAction(SmsAction.Unsubscribe.Open) } },
                        changeMode = { byMessage ->
                            close {
                                if (byMessage != state.spamByMessage) onAction(SmsAction.ToggleSpamListMode)
                            }
                        },
                    )
                    SpamToolsPage.History -> SpamHistoryPanel(
                        scanUpdates.collectAsStateWithLifecycle(initialValue = null).value, state, onAction,
                    )
                    SpamToolsPage.Adaptive, SpamToolsPage.Patterns -> AdaptiveSpamPanel(
                        adaptiveUpdates.collectAsStateWithLifecycle(initialValue = null).value,
                        state,
                        showPatterns = page == SpamToolsPage.Patterns,
                        onManagePatterns = { onNavigate(SpamToolsPage.Patterns) },
                        onAction = onAction,
                    )
                }
            }
        }
    }
}

@Composable
private fun SpamToolsMenu(
    byMessage: Boolean,
    showHistory: () -> Unit,
    showAdaptive: () -> Unit,
    showUnsubscribe: () -> Unit,
    changeMode: (Boolean) -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(
            start = Space.gutter, end = Space.gutter, bottom = Space.medium,
        ),
        verticalArrangement = Arrangement.spacedBy(Space.medium),
    ) {
        SpamToolCard {
            Text(
                stringResource(R.string.sms_spam_view_mode),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                SpamModeChoice(R.string.sms_spam_show_conversations, R.drawable.ic_inbox, !byMessage) { changeMode(false) }
                SpamModeChoice(R.string.sms_spam_show_messages, R.drawable.ic_thread_category, byMessage) { changeMode(true) }
            }
        }
        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
            Column {
                DestinationRow(R.string.sms_scan_title, R.string.sms_scan_menu_description, R.drawable.ic_search, onClick = showHistory)
                HorizontalDivider(Modifier.padding(horizontal = Space.medium), color = MaterialTheme.colorScheme.outlineVariant)
                DestinationRow(R.string.sms_adaptive_title, R.string.sms_adaptive_menu_description, R.drawable.ic_filter, onClick = showAdaptive)
                HorizontalDivider(Modifier.padding(horizontal = Space.medium), color = MaterialTheme.colorScheme.outlineVariant)
                DestinationRow(
                    R.string.sms_unsubscribe_title, R.string.sms_unsubscribe_menu_description, R.drawable.ic_bell,
                    onClick = showUnsubscribe,
                )
            }
        }
    }
}

@Composable
private fun SpamModeChoice(@StringRes label: Int, @DrawableRes icon: Int, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        contentColor = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = Space.touch)
                .selectable(selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = Space.small, vertical = Space.tiny),
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(icon), null)
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            RadioButton(selected = selected, onClick = null)
        }
    }
}

@Composable
internal fun SpamToolCard(content: @Composable () -> Unit) {
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().padding(Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) { content() }
    }
}
