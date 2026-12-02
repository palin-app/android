package org.persiansms.app

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.AppSettings
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.DarkUnreadBadge
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.showLoadingFeedback
import org.persiansms.app.design.PageToolbar
import org.persiansms.app.design.Space
import org.persiansms.app.design.glassSurface
import org.persiansms.app.feature.onboarding.OnboardingScreen
import org.persiansms.app.feature.settings.SettingsScreen
import org.persiansms.app.feature.settings.NotificationSettingsScreen
import org.persiansms.app.feature.sms.Composer
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsContactsScreen
import org.persiansms.app.feature.sms.SmsInboxScreen
import org.persiansms.app.feature.sms.SmsRoute
import org.persiansms.app.feature.sms.SmsSettings
import org.persiansms.app.feature.sms.SmsSurface
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.sms.MAX_INBOX_UNREAD_BADGE
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsMessageRow
import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

private enum class AppPage { Loading, Onboarding, Main }

private enum class Destination(
    @StringRes val title: Int,
    @DrawableRes val icon: Int,
    @StringRes val description: Int? = null,
    val depth: Int = 0,
) {
    Inbox(R.string.tab_inbox, R.drawable.ic_inbox),
    Contacts(R.string.tab_contacts, R.drawable.ic_people),
    ContactComposer(R.string.sms_new_conversation, R.drawable.ic_add, depth = 1),
    More(R.string.sms_more_options, R.drawable.ic_more, depth = 1),
    Spam(R.string.tab_spam, R.drawable.ic_spam, R.string.sms_spam_menu_description, depth = 2),
    Settings(R.string.tab_settings, R.drawable.ic_settings, R.string.sms_settings_menu_description, depth = 2),
    Notifications(R.string.notification_settings_title, R.drawable.ic_settings, depth = 3),
}

private val mainDestinations = listOf(Destination.Inbox, Destination.Contacts)
private val menuDestinations = listOf(Destination.Spam, Destination.Settings)

@Composable
internal fun PersianSmsApp(
    state: AppUiState,
    onAction: (AppAction) -> Unit,
    smsState: SmsUiState = SmsUiState(),
    inboxPages: Flow<PagingData<SmsConversation>> = flowOf(PagingData.empty()),
    folderPickerPages: Flow<PagingData<SmsConversation>> = flowOf(PagingData.empty()),
    threadPages: Flow<PagingData<SmsMessageRow>> = flowOf(PagingData.empty()),
    spamPages: Flow<PagingData<SmsConversation>> = flowOf(PagingData.empty()),
    spamThreadPages: Flow<PagingData<SmsMessageRow>> = flowOf(PagingData.empty()),
    spamScan: Flow<SmsScan?> = emptyFlow(),
    adaptiveSpam: Flow<AdaptiveSpamState?> = emptyFlow(),
    onSmsAction: (SmsAction) -> Unit = {},
    contacts: SmsContacts? = null,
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
        Box(Modifier.fillMaxSize()) {
            val page = when {
                state.loading -> AppPage.Loading
                state.settings.onboardingComplete -> AppPage.Main
                else -> AppPage.Onboarding
            }
            AnimatedPage(page, Modifier.fillMaxSize(), direction = { from, _ ->
                if (from == AppPage.Onboarding) 1 else 0
            }) { visiblePage ->
                Box(
                    if (visiblePage == AppPage.Main) Modifier.fillMaxSize()
                    else Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                ) {
                    when (visiblePage) {
                        AppPage.Loading -> if (showLoadingFeedback(true)) {
                            val loading = stringResource(R.string.app_loading)
                            BrandLockup(Modifier.align(Alignment.Center).semantics(mergeDescendants = true) { stateDescription = loading })
                        }
                        AppPage.Onboarding -> OnboardingScreen(
                            access = smsState.access,
                            onRequestAccess = { onSmsAction(SmsAction.RequestInitialAccess) },
                            onSkip = { onAction(AppAction.CompleteOnboarding) },
                        )
                        AppPage.Main -> AppShell(
                            settings = state.settings,
                            language = state.language,
                            onAction = onAction,
                            smsState = smsState,
                            inboxPages = inboxPages,
                            folderPickerPages = folderPickerPages,
                            threadPages = threadPages,
                            spamPages = spamPages,
                            spamThreadPages = spamThreadPages,
                            spamScan = spamScan,
                            adaptiveSpam = adaptiveSpam,
                            onSmsAction = onSmsAction,
                            contacts = contacts,
                        )
                    }
                }
            }
            SnackbarHost(
                hostState = snackbars,
                modifier = Modifier.align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                    .widthIn(max = Space.contentWidth),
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
    folderPickerPages: Flow<PagingData<SmsConversation>>,
    threadPages: Flow<PagingData<SmsMessageRow>>,
    spamPages: Flow<PagingData<SmsConversation>>,
    spamThreadPages: Flow<PagingData<SmsMessageRow>>,
    spamScan: Flow<SmsScan?>,
    adaptiveSpam: Flow<AdaptiveSpamState?>,
    onSmsAction: (SmsAction) -> Unit,
    contacts: SmsContacts?,
) {
    var selected by rememberSaveable { mutableStateOf(Destination.Inbox) }
    var returnTo by rememberSaveable { mutableStateOf(Destination.Inbox) }
    var menuOrigin by rememberSaveable { mutableStateOf(Destination.Inbox) }
    var opened by rememberSaveable { mutableStateOf(0L) }
    val scrollStates = rememberSaveableStateHolder()
    val openingInbox = smsState.openInbox != 0L && opened != smsState.openInbox
    val composingFromContacts = selected == Destination.Contacts &&
        (smsState.route as? SmsRoute.Composer)?.fromContacts == true
    val visibleDestination = when {
        openingInbox -> Destination.Inbox
        composingFromContacts -> Destination.ContactComposer
        else -> selected
    }
    fun goBack() {
        selected = when {
            selected == Destination.Notifications -> Destination.Settings
            selected == Destination.More -> menuOrigin
            selected in mainDestinations -> Destination.Inbox
            else -> returnTo
        }
    }
    val openMore = {
        if (selected in mainDestinations) {
            menuOrigin = selected
            selected = Destination.More
        }
    }
    BackHandler(enabled = visibleDestination != Destination.Inbox) {
        if (composingFromContacts) onSmsAction(SmsAction.Back) else goBack()
    }
    LaunchedEffect(smsState.openInbox) {
        if (openingInbox) {
            opened = smsState.openInbox
            selected = Destination.Inbox
        }
    }
    LaunchedEffect(smsState.unsubscribe.open) {
        if (smsState.unsubscribe.open && selected != Destination.Spam) {
            returnTo = selected.takeIf { it in mainDestinations || it == Destination.More } ?: Destination.Inbox
            selected = Destination.Spam
        }
    }
    LaunchedEffect(selected) {
        onSmsAction(
            SmsAction.SurfaceShown(
                when (selected) {
                    Destination.Inbox -> SmsSurface.Inbox
                    Destination.Spam -> SmsSurface.Spam
                    Destination.Contacts -> SmsSurface.Contacts
                    else -> SmsSurface.Other
                },
            ),
        )
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .imePadding(),
    ) {
        val density = LocalDensity.current
        val bottomInset = with(density) {
            (WindowInsets.safeDrawing.getBottom(this) - WindowInsets.ime.getBottom(this)).coerceAtLeast(0).toDp()
        }
        val wide = maxWidth >= 600.dp && maxHeight - bottomInset >= 320.dp
        val primary = visibleDestination in mainDestinations &&
            (visibleDestination != Destination.Inbox || smsState.route == SmsRoute.Inbox)
        val showBottomNavigation = !wide && primary
        var navigationHeight by remember(density) { mutableStateOf(84.dp) }
        val bottomOverlay = if (showBottomNavigation) navigationHeight + bottomInset + Space.small else 0.dp
        Box(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize().padding(bottom = if (showBottomNavigation) 0.dp else bottomInset)) {
                if (wide && primary) {
                    SideNavigation(visibleDestination) { selected = it }
                }

                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    AnimatedPage(
                        page = visibleDestination,
                        modifier = Modifier.widthIn(max = Space.contentWidth).fillMaxSize(),
                        direction = { from, to -> to.depth.compareTo(from.depth) },
                    ) { destination ->
                        scrollStates.SaveableStateProvider(destination.name) {
                            val scrollable = destination == Destination.More || destination == Destination.Settings ||
                                destination == Destination.Notifications
                            val inboxList = destination == Destination.Inbox && smsState.route == SmsRoute.Inbox
                            Column(
                                Modifier.fillMaxSize().padding(horizontal = if (wide) Space.medium else 10.dp)
                                    .padding(
                                        top = if (inboxList) 0.dp else Space.small,
                                        bottom = if (showBottomNavigation) 0.dp else Space.small,
                                    ),
                            ) {
                                val spamThread = (smsState.route as? SmsRoute.Thread)?.spam == true
                                if (scrollable || destination == Destination.Spam && !spamThread) {
                                    PageToolbar(destination.title, ::goBack)
                                }
                                when (destination) {
                                    Destination.Inbox, Destination.Spam -> SmsInboxScreen(
                                        state = smsState,
                                        contacts = contacts,
                                        inboxPages = if (destination == Destination.Spam) spamPages else inboxPages,
                                        folderPickerPages = folderPickerPages,
                                        threadPages = if (destination == Destination.Spam) spamThreadPages else threadPages,
                                        spamScan = spamScan,
                                        adaptiveSpam = adaptiveSpam,
                                        onOpenMenu = openMore,
                                        defaultTextScale = settings.messageTextScale,
                                        onAction = onSmsAction,
                                        spam = destination == Destination.Spam,
                                        bottomOverlay = bottomOverlay,
                                    )
                                    Destination.Contacts -> SmsContactsScreen(smsState, contacts, openMore, onSmsAction, bottomOverlay)
                                    Destination.ContactComposer -> Composer(smsState, onSmsAction)
                                    Destination.More -> MoreOptions {
                                        returnTo = Destination.More
                                        selected = it
                                    }
                                    Destination.Settings, Destination.Notifications -> Column(
                                        Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                                            .padding(top = Space.small, bottom = Space.medium),
                                    ) {
                                        if (destination == Destination.Settings) {
                                            SettingsScreen(settings, language, onAction, onOpenNotifications = {
                                                selected = Destination.Notifications
                                            }) { SmsSettings(smsState, onSmsAction) }
                                        } else {
                                            NotificationSettingsScreen(
                                                settings.notifications, smsState, onAction, onSmsAction,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (showBottomNavigation) {
                val background = MaterialTheme.colorScheme.background
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(56.dp + bottomInset)
                        .background(
                            Brush.verticalGradient(
                                0f to background.copy(alpha = 0f),
                                0.24f to background.copy(alpha = 0.10f),
                                0.52f to background.copy(alpha = 0.45f),
                                0.8f to background.copy(alpha = 0.86f),
                                1f to background,
                            ),
                        ),
                )
                BottomNavigation(
                    visibleDestination,
                    smsState.inboxUnread,
                    Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset).onSizeChanged {
                        navigationHeight = with(density) { it.height.toDp() }
                    },
                ) { selected = it }
            }
        }
    }
}

@Composable
private fun MoreOptions(onSelect: (Destination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = Space.small),
        verticalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        for (destination in menuDestinations) {
            Surface(
                onClick = { onSelect(destination) },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = colors.surfaceContainerLow,
                contentColor = colors.onSurface,
            ) {
                Column(
                    Modifier.fillMaxWidth().heightIn(min = Space.touch)
                        .padding(horizontal = Space.medium, vertical = Space.small),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(stringResource(destination.title), style = MaterialTheme.typography.titleMedium)
                    destination.description?.let {
                        Text(
                            stringResource(it),
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomNavigation(selected: Destination, unread: Int, modifier: Modifier, onSelect: (Destination) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val glass = if (dark) Modifier.glassSurface(CircleShape, colors.surfaceContainer) else Modifier
    Surface(
        modifier = modifier.widthIn(max = 240.dp * fontScale).fillMaxWidth()
            .padding(start = Space.medium, top = Space.small, end = Space.medium, bottom = 20.dp)
            .then(glass),
        color = if (dark) Color.Transparent else colors.surfaceContainer.copy(alpha = 0.90f),
        shape = CircleShape,
    ) {
        Row(
            Modifier.selectableGroup().padding(Space.tiny).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            mainDestinations.forEach { destination ->
                val active = selected == destination
                val indicator by animateColorAsState(
                    if (active) colors.primaryContainer.copy(alpha = if (dark) 0.68f else 0.90f) else Color.Transparent,
                    tween(AppMotion.feedbackMillis, easing = AppMotion.standard),
                    label = "tab indicator",
                )
                Surface(
                    modifier = Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(destination) }),
                    shape = CircleShape,
                    color = indicator,
                    contentColor = when {
                        active -> colors.onPrimaryContainer
                        dark -> colors.secondary
                        else -> colors.onSurfaceVariant
                    },
                ) {
                    Column(
                        Modifier.heightIn(min = Space.touch).padding(horizontal = Space.tiny, vertical = Space.tiny),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        when (destination) {
                            Destination.Inbox -> BadgedBox(badge = {
                                if (unread > 0) InboxUnreadBadge(unread, dark)
                            }) { AppIcon(R.drawable.ic_chat_tab) }
                            else -> AppIcon(R.drawable.ic_person)
                        }
                        Text(
                            stringResource(destination.title),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InboxUnreadBadge(count: Int, dark: Boolean) {
    val colors = MaterialTheme.colorScheme
    val limit = MAX_INBOX_UNREAD_BADGE
    val number = localizedNumber(minOf(count, limit))
    val overflow = count > limit
    val label = if (overflow) stringResource(R.string.sms_unread_badge_more, number)
    else pluralStringResource(R.plurals.sms_unread, count, number)
    Badge(
        containerColor = if (dark) DarkUnreadBadge else colors.tertiaryContainer,
        contentColor = if (dark) Color.White else colors.onTertiaryContainer,
    ) {
        Text(
            if (overflow) stringResource(R.string.sms_unread_badge_overflow, number) else number,
            modifier = Modifier.clearAndSetSemantics { contentDescription = label },
            style = MaterialTheme.typography.labelSmall,
        )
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
