package org.persiansms.app

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.AppSettings
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.Motion
import org.persiansms.app.design.Space
import org.persiansms.app.feature.onboarding.OnboardingScreen
import org.persiansms.app.feature.protection.ProtectionAction
import org.persiansms.app.feature.protection.ProtectionScreen
import org.persiansms.app.feature.protection.ProtectionUiState
import org.persiansms.app.feature.settings.SettingsScreen
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsArchiveScreen
import org.persiansms.app.feature.sms.SmsInboxScreen
import org.persiansms.app.feature.sms.SmsSettings
import org.persiansms.app.feature.sms.SmsSurface
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.sms.SmsContacts

private enum class Destination(@StringRes val title: Int, @DrawableRes val icon: Int) {
    Inbox(R.string.tab_inbox, R.drawable.ic_inbox),
    Archive(R.string.tab_archive, R.drawable.ic_archive),
    Protection(R.string.tab_protection, R.drawable.ic_shield),
    Settings(R.string.tab_settings, R.drawable.ic_settings),
}

@Composable
internal fun PersianSmsApp(
    state: AppUiState,
    onAction: (AppAction) -> Unit,
    smsState: SmsUiState = SmsUiState(),
    onSmsAction: (SmsAction) -> Unit = {},
    contacts: SmsContacts? = null,
    protectionState: ProtectionUiState = ProtectionUiState(),
    onProtectionAction: (ProtectionAction) -> Unit = {},
) {
    val snackbars = remember { SnackbarHostState() }
    val notice = (state.notice ?: smsState.notice)?.let { stringResource(it) }

    LaunchedEffect(notice) {
        if (notice != null) {
            snackbars.showSnackbar(notice, withDismissAction = true)
            if (state.notice != null) onAction(AppAction.DismissNotice) else onSmsAction(SmsAction.DismissNotice)
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                !state.settings.onboardingComplete -> OnboardingScreen(
                    smsRoleHeld = smsState.access.held,
                    smsSetup = {
                        if (smsState.access.roleReady) SmsSettings(smsState, onSmsAction)
                    },
                    onContinue = { onAction(AppAction.CompleteOnboarding) },
                )
                else -> AppShell(
                    state.settings, state.language, onAction, smsState, onSmsAction, contacts,
                    protectionState, onProtectionAction,
                )
            }
            SnackbarHost(
                hostState = snackbars,
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = Space.contentWidth),
            )
        }
    }
}

@Composable
private fun AppShell(
    settings: AppSettings,
    language: AppLanguage,
    onAction: (AppAction) -> Unit,
    smsState: SmsUiState,
    onSmsAction: (SmsAction) -> Unit,
    contacts: SmsContacts?,
    protectionState: ProtectionUiState,
    onProtectionAction: (ProtectionAction) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(Destination.Inbox) }
    var opened by rememberSaveable { mutableStateOf(0L) }
    val scrollStates = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme
    BackHandler(enabled = selected != Destination.Inbox) { selected = Destination.Inbox }
    LaunchedEffect(smsState.openInbox) {
        if (smsState.openInbox != 0L && opened != smsState.openInbox) {
            opened = smsState.openInbox
            selected = Destination.Inbox
        }
    }
    LaunchedEffect(selected) {
        onSmsAction(
            SmsAction.SurfaceShown(
                when (selected) {
                    Destination.Inbox -> SmsSurface.Inbox
                    Destination.Archive -> SmsSurface.Archive
                    else -> SmsSurface.Other
                },
            ),
        )
    }
    LaunchedEffect(selected, smsState.access.read) {
        onProtectionAction(ProtectionAction.Visible(selected == Destination.Protection && smsState.access.read))
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp && maxHeight >= 320.dp
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            BrandLockup(
                Modifier.widthIn(max = Space.contentWidth)
                    .fillMaxWidth()
                    .padding(horizontal = Space.gutter, vertical = Space.compact),
            )
            HorizontalDivider(color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth().weight(1f)) {
                if (wide) {
                    SideNavigation(selected) { selected = it }
                    VerticalDivider(color = colors.outlineVariant)
                }

                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    Crossfade(
                        targetState = selected,
                        modifier = Modifier.widthIn(max = Space.contentWidth).fillMaxSize(),
                        animationSpec = tween(Motion.ScreenFadeMillis),
                        label = "destination",
                    ) { destination ->
                        scrollStates.SaveableStateProvider(destination.name) {
                            val scrollable = destination == Destination.Settings
                            Box(
                                Modifier.fillMaxSize()
                                    .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                                    .padding(horizontal = Space.gutter, vertical = Space.gutter),
                            ) {
                                when (destination) {
                                    Destination.Inbox -> SmsInboxScreen(smsState, contacts, onSmsAction)
                                    Destination.Archive -> SmsArchiveScreen(smsState, onSmsAction)
                                    Destination.Protection -> ProtectionScreen(
                                        filteringActive = smsState.access.held && smsState.access.read && smsState.access.receive,
                                        canRead = smsState.access.read,
                                        state = protectionState,
                                        onAction = onProtectionAction,
                                    )
                                    Destination.Settings -> SettingsScreen(settings, language, onAction) {
                                        SmsSettings(smsState, onSmsAction)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!wide) {
                HorizontalDivider(color = colors.outlineVariant)
                BottomNavigation(selected) { selected = it }
            }
        }
    }
}

@Composable
private fun BottomNavigation(selected: Destination, onSelect: (Destination) -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surface) {
        Box(contentAlignment = Alignment.Center) {
            NavigationBar(
                modifier = Modifier.widthIn(max = Space.contentWidth).fillMaxWidth(),
                containerColor = MaterialTheme.colorScheme.surface,
                tonalElevation = 0.dp,
                windowInsets = WindowInsets(0, 0, 0, 0),
            ) {
                Destination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = selected == destination,
                        onClick = { onSelect(destination) },
                        icon = { AppIcon(destination.icon) },
                        label = { DestinationLabel(destination) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SideNavigation(selected: Destination, onSelect: (Destination) -> Unit) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surface,
        windowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Destination.entries.forEach { destination ->
                NavigationRailItem(
                    selected = selected == destination,
                    onClick = { onSelect(destination) },
                    icon = { AppIcon(destination.icon) },
                    label = { DestinationLabel(destination) },
                )
            }
        }
    }
}

@Composable
private fun DestinationLabel(destination: Destination) {
    Text(
        stringResource(destination.title),
        style = MaterialTheme.typography.labelMedium,
        textAlign = TextAlign.Center,
    )
}
