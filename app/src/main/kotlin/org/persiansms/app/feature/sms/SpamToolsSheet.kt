package org.persiansms.app.feature.sms

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.persiansms.app.R
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.data.sms.ScanStatus
import org.persiansms.app.sms.HistoryScanProgress
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.SlidingSheet
import org.persiansms.app.design.Space
import org.persiansms.app.design.TonalIcon
import org.persiansms.app.feature.sms.unsubscribe.BulkUnsubscribePanel

internal enum class SpamToolsPage(@StringRes val title: Int, val parent: SpamToolsPage? = null) {
    Menu(R.string.sms_spam_tools),
    History(R.string.sms_scan_title, Menu),
    Adaptive(R.string.sms_adaptive_title, Menu),
    Patterns(R.string.sms_palay_history, Adaptive),
    Unsubscribe(R.string.sms_unsubscribe_title, Menu),
}

@StringRes
internal fun ScanStatus.label(): Int = when (this) {
    ScanStatus.RUNNING -> R.string.sms_scan_running
    ScanStatus.PAUSED -> R.string.sms_scan_paused
    ScanStatus.CANCELLED -> R.string.sms_scan_cancelled
    ScanStatus.COMPLETE -> R.string.sms_scan_complete
    ScanStatus.FAILED -> R.string.sms_scan_failed
}

@Composable
internal fun SpamToolsSheet(
    page: SpamToolsPage,
    state: SmsUiState,
    scanUpdates: Flow<HistoryScanProgress?>,
    adaptiveUpdates: Flow<AdaptiveSpamState?>,
    onNavigate: (SpamToolsPage?) -> Unit,
    unsubscribeFromTools: Boolean,
    onAction: (SmsAction) -> Unit,
) {
    val pageState = rememberSaveableStateHolder()
    if (page == SpamToolsPage.History) {
        val dispatch = rememberUpdatedState(onAction)
        LifecycleResumeEffect(Unit) {
            dispatch.value(SmsAction.SetSpamHistoryVisible(true))
            onPauseOrDispose { dispatch.value(SmsAction.SetSpamHistoryVisible(false)) }
        }
    }
    LaunchedEffect(unsubscribeFromTools) {
        if (unsubscribeFromTools) onAction(SmsAction.Unsubscribe.Open)
    }
    val close = {
        if (page == SpamToolsPage.Unsubscribe) onAction(SmsAction.Unsubscribe.Close)
        onNavigate(null)
    }
    val parent = page.parent.takeUnless { page == SpamToolsPage.Unsubscribe && !unsubscribeFromTools }
    val back = parent?.let { previous ->
        {
            if (page == SpamToolsPage.Unsubscribe) onAction(SmsAction.Unsubscribe.Close)
            onNavigate(previous)
        }
    }
    SlidingSheet(
        onDismiss = close,
        gesturesEnabled = page == SpamToolsPage.Menu,
        dismissOnOutside = page != SpamToolsPage.Unsubscribe,
        onBack = back ?: close.takeIf { page == SpamToolsPage.Unsubscribe },
    ) { enabled, dismissThen ->
        AnimatedPage(
            page,
            modifier = Modifier.fillMaxWidth(),
            direction = { from, to -> to.ordinal.compareTo(from.ordinal) },
            animateSize = true,
        ) { visiblePage ->
            pageState.SaveableStateProvider(visiblePage.name) {
                val height = if (visiblePage == SpamToolsPage.Menu) Modifier else Modifier.fillMaxHeight(0.9f)
                Column(height.fillMaxWidth()) {
                    if (visiblePage != SpamToolsPage.Unsubscribe) {
                        SheetHeader(
                            visiblePage.title,
                            onClose = { dismissThen {} },
                            onBack = back,
                            enabled = enabled,
                        )
                    }
                    when (visiblePage) {
                        SpamToolsPage.Menu -> SpamToolsMenu(
                            remember(scanUpdates) { scanUpdates.map { it?.scan?.status }.distinctUntilChanged() }
                                .collectAsStateWithLifecycle(initialValue = null).value,
                            remember(adaptiveUpdates) { adaptiveUpdates.map { it?.learning }.distinctUntilChanged() }
                                .collectAsStateWithLifecycle(initialValue = null).value,
                            enabled,
                            showHistory = { onNavigate(SpamToolsPage.History) },
                            showAdaptive = { onNavigate(SpamToolsPage.Adaptive) },
                            showUnsubscribe = { onNavigate(SpamToolsPage.Unsubscribe) },
                        )
                        SpamToolsPage.History -> SpamHistoryPanel(
                            scanUpdates, state, onAction,
                        )
                        SpamToolsPage.Adaptive, SpamToolsPage.Patterns -> AdaptiveSpamPanel(
                            adaptiveUpdates.collectAsStateWithLifecycle(initialValue = null).value,
                            state,
                            showPatterns = visiblePage == SpamToolsPage.Patterns,
                            onManagePatterns = { onNavigate(SpamToolsPage.Patterns) },
                            onAction = onAction,
                        )
                        SpamToolsPage.Unsubscribe -> BulkUnsubscribePanel(
                            state, enabled, onClose = { dismissThen {} }, onBackToTools = back, onAction = onAction,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpamToolsMenu(
    scanStatus: ScanStatus?,
    learning: Boolean?,
    enabled: Boolean,
    showHistory: () -> Unit,
    showAdaptive: () -> Unit,
    showUnsubscribe: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(
            start = Space.medium, end = Space.medium, bottom = Space.medium,
        ),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SpamToolDestination(
            R.string.sms_scan_title, R.string.sms_scan_menu_description, R.drawable.ic_search,
            scanStatus?.label(), enabled, onClick = showHistory,
        )
        SpamToolDestination(
            R.string.sms_adaptive_title, R.string.sms_adaptive_menu_description, R.drawable.ic_filter,
            null, enabled, learning = learning, onClick = showAdaptive,
        )
        SpamToolDestination(
            R.string.sms_unsubscribe_title, R.string.sms_unsubscribe_menu_description, R.drawable.ic_mute,
            null, enabled, onClick = showUnsubscribe,
        )
    }
}

@Composable
private fun SpamToolDestination(
    @StringRes label: Int,
    @StringRes description: Int,
    @DrawableRes icon: Int,
    @StringRes status: Int?,
    enabled: Boolean,
    learning: Boolean? = null,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val accent = when (learning) {
        true -> if (dark) Color(0xFF72DCA3) else Color(0xFF176D45)
        false -> if (dark) Color(0xFFFF919D) else Color(0xFFA83249)
        null -> null
    }
    val cardColor = accent?.copy(alpha = 0.07f)?.compositeOver(colors.surfaceContainer) ?: colors.surfaceContainer
    val learningState = learning?.let {
        stringResource(if (it) R.string.sms_spam_tools_learning_on else R.string.sms_spam_tools_learning_off)
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics {
            if (learningState != null) stateDescription = learningState
        },
        shape = MaterialTheme.shapes.large,
        color = cardColor,
        border = accent?.let { BorderStroke(1.5.dp, it) },
    ) {
        Row(
            Modifier.heightIn(min = Space.touch).padding(Space.medium),
            horizontalArrangement = Arrangement.spacedBy(Space.compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                TonalIcon(icon)
                if (learning != null && accent != null) {
                    Surface(
                        modifier = Modifier.align(Alignment.BottomEnd).size(18.dp),
                        shape = CircleShape,
                        color = accent,
                        contentColor = if (dark) colors.surface else Color.White,
                        border = BorderStroke(1.dp, cardColor),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painterResource(if (learning) R.drawable.ic_check else R.drawable.ic_close),
                                contentDescription = null,
                                modifier = Modifier.size(11.dp),
                            )
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                Text(stringResource(label), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(description), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                if (status != null) {
                    Text(stringResource(status), style = MaterialTheme.typography.labelMedium, color = colors.primary)
                }
            }
            Icon(
                painterResource(R.drawable.ic_arrow_forward), contentDescription = null,
                modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun SpamToolCard(content: @Composable () -> Unit) {
    AppPanel(color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().padding(Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) { content() }
    }
}
