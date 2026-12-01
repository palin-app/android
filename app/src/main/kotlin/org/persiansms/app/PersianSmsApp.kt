package org.persiansms.app

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.AppSettings
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.Motion
import org.persiansms.app.design.ScreenLoading
import org.persiansms.app.design.ScreenLoadingHost
import org.persiansms.app.design.ScreenLoadingScope
import org.persiansms.app.design.Space
import org.persiansms.app.feature.onboarding.OnboardingScreen
import org.persiansms.app.feature.protection.ProtectionAction
import org.persiansms.app.feature.protection.ProtectionScreen
import org.persiansms.app.feature.protection.ProtectionUiState
import org.persiansms.app.feature.settings.SettingsScreen
import org.persiansms.app.feature.settings.NotificationSettingsScreen
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsArchiveScreen
import org.persiansms.app.feature.sms.SmsContactsScreen
import org.persiansms.app.feature.sms.SmsIconButton
import org.persiansms.app.feature.sms.SmsInboxScreen
import org.persiansms.app.feature.sms.SmsMenuItem
import org.persiansms.app.feature.sms.SmsRoute
import org.persiansms.app.feature.sms.SmsSettings
import org.persiansms.app.feature.sms.SmsSurface
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.ReviewMessage
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

private enum class Destination(@StringRes val title: Int, @DrawableRes val icon: Int) {
    Inbox(R.string.tab_inbox, R.drawable.ic_inbox),
    Contacts(R.string.tab_contacts, R.drawable.ic_people),
    Archive(R.string.tab_archive, R.drawable.ic_archive),
    Protection(R.string.tab_protection, R.drawable.ic_shield),
    Settings(R.string.tab_settings, R.drawable.ic_settings),
    Notifications(R.string.notification_settings_title, R.drawable.ic_settings),
}

private val mainDestinations = listOf(Destination.Inbox, Destination.Contacts)

@Composable
internal fun PersianSmsApp(
    state: AppUiState,
    onAction: (AppAction) -> Unit,
    smsState: SmsUiState = SmsUiState(),
    inboxPages: Flow<PagingData<SmsConversation>> = flowOf(PagingData.empty()),
    threadPages: Flow<PagingData<SmsMessageRow>> = flowOf(PagingData.empty()),
    archivePages: Flow<PagingData<SmsMessageRow>> = flowOf(PagingData.empty()),
    onSmsAction: (SmsAction) -> Unit = {},
    contacts: SmsContacts? = null,
    protectionState: ProtectionUiState = ProtectionUiState(),
    reviewPages: Flow<PagingData<ReviewMessage>> = flowOf(PagingData.empty()),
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
        ScreenLoadingHost(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            when {
                state.loading -> ScreenLoading()
                !state.settings.onboardingComplete -> OnboardingScreen(
                    smsRoleHeld = smsState.access.held,
                    smsRoleAvailable = smsState.access.roleReady && smsState.access.available,
                    onRequestAccess = { onSmsAction(SmsAction.RequestInitialAccess) },
                    onSkip = { onAction(AppAction.CompleteOnboarding) },
                )
                else -> AppShell(
                    settings = state.settings,
                    language = state.language,
                    onAction = onAction,
                    smsState = smsState,
                    inboxPages = inboxPages,
                    threadPages = threadPages,
                    archivePages = archivePages,
                    onSmsAction = onSmsAction,
                    contacts = contacts,
                    protectionState = protectionState,
                    reviewPages = reviewPages,
                    onProtectionAction = onProtectionAction,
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
    inboxPages: Flow<PagingData<SmsConversation>>,
    threadPages: Flow<PagingData<SmsMessageRow>>,
    archivePages: Flow<PagingData<SmsMessageRow>>,
    onSmsAction: (SmsAction) -> Unit,
    contacts: SmsContacts?,
    protectionState: ProtectionUiState,
    reviewPages: Flow<PagingData<ReviewMessage>>,
    onProtectionAction: (ProtectionAction) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf(Destination.Inbox) }
    var returnTo by rememberSaveable { mutableStateOf(Destination.Inbox) }
    var opened by rememberSaveable { mutableStateOf(0L) }
    val scrollStates = rememberSaveableStateHolder()
    fun goBack() {
        selected = when {
            selected == Destination.Notifications -> Destination.Settings
            selected in mainDestinations -> Destination.Inbox
            else -> returnTo
        }
    }
    BackHandler(enabled = selected != Destination.Inbox) {
        goBack()
    }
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
                    Destination.Contacts -> SmsSurface.Contacts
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
        val primary = selected in mainDestinations && (selected != Destination.Inbox || smsState.route == SmsRoute.Inbox)
        val menu = Destination.entries.filter { it !in mainDestinations && it != Destination.Notifications }.map { destination ->
            SmsMenuItem(destination.title) {
                returnTo = selected
                selected = destination
            }
        }
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().weight(1f)) {
                if (wide && primary) {
                    SideNavigation(selected) { selected = it }
                }

                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    Crossfade(
                        targetState = selected,
                        modifier = Modifier.widthIn(max = Space.contentWidth).fillMaxSize(),
                        animationSpec = tween(Motion.ScreenFadeMillis),
                        label = "destination",
                    ) { destination ->
                        ScreenLoadingScope(enabled = destination == selected) {
                            scrollStates.SaveableStateProvider(destination.name) {
                                val scrollable = destination == Destination.Settings || destination == Destination.Notifications
                                Column(
                                    Modifier.fillMaxSize()
                                        .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                                        .padding(horizontal = Space.medium, vertical = Space.small),
                                ) {
                                    if (destination !in mainDestinations) {
                                        SmsIconButton(R.drawable.ic_back, R.string.sms_back, ::goBack)
                                    }
                                    when (destination) {
                                        Destination.Inbox -> SmsInboxScreen(
                                            state = smsState,
                                            contacts = contacts,
                                            inboxPages = inboxPages,
                                            threadPages = threadPages,
                                            menu = menu,
                                            defaultTextScale = settings.messageTextScale,
                                            onAction = onSmsAction,
                                        )
                                        Destination.Contacts -> SmsContactsScreen(smsState, menu, onSmsAction)
                                        Destination.Archive -> SmsArchiveScreen(smsState, archivePages, onSmsAction)
                                        Destination.Protection -> ProtectionScreen(
                                            filteringActive = smsState.access.held && smsState.access.read && smsState.access.receive,
                                            canRead = smsState.access.read,
                                            state = protectionState,
                                            review = reviewPages,
                                            onAction = onProtectionAction,
                                        )
                                        Destination.Settings -> SettingsScreen(settings, language, onAction) {
                                            OutlinedButton(
                                                onClick = { selected = Destination.Notifications },
                                                modifier = Modifier.fillMaxWidth().heightIn(min = Space.touch),
                                            ) {
                                                Text(stringResource(R.string.notification_settings_title))
                                            }
                                            SmsSettings(smsState, onSmsAction)
                                        }
                                        Destination.Notifications -> NotificationSettingsScreen(
                                            settings.notifications, smsState, onAction, onSmsAction,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!wide && primary) {
                BottomNavigation(selected) { selected = it }
            }
        }
    }
}

@Composable
private fun BottomNavigation(selected: Destination, onSelect: (Destination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small),
        color = colors.surfaceContainer,
        shape = MaterialTheme.shapes.large,
    ) {
        Row(
            Modifier.selectableGroup().padding(Space.tiny),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            mainDestinations.forEach { destination ->
                val active = selected == destination
                Surface(
                    modifier = Modifier.weight(1f).clip(shape)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(destination) }),
                    shape = shape,
                    color = if (active) colors.primaryContainer else colors.surfaceContainer,
                    contentColor = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant,
                ) {
                    Row(
                        Modifier.heightIn(min = Space.touch).padding(horizontal = Space.small, vertical = Space.tiny),
                        horizontalArrangement = Arrangement.spacedBy(Space.small, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIcon(destination.icon)
                        DestinationLabel(destination)
                    }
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
            mainDestinations.forEach { destination ->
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
