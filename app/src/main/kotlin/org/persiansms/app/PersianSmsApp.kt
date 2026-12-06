package org.persiansms.app

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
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
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.data.sms.SmsScan
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticStage
import org.persiansms.app.diagnostics.Diagnostics
import org.persiansms.app.diagnostics.performance.PerfScreen
import org.persiansms.app.diagnostics.performance.PerformanceSettings
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.unreadBadgeColor
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.showLoadingFeedback
import org.persiansms.app.design.PageToolbar
import org.persiansms.app.design.Space
import org.persiansms.app.design.floatingBarTint
import org.persiansms.app.design.lightFloatingShadow
import org.persiansms.app.design.glassSurface
import org.persiansms.app.feature.onboarding.OnboardingScreen
import org.persiansms.app.feature.settings.SettingsScreen
import org.persiansms.app.feature.settings.SettingsPage
import org.persiansms.app.feature.settings.AboutSettings
import org.persiansms.app.feature.settings.DiagnosticsSettings
import org.persiansms.app.feature.sms.ClassificationReportSheet
import org.persiansms.app.feature.settings.AppearanceSettings
import org.persiansms.app.feature.settings.LanguageSettings
import org.persiansms.app.feature.settings.CalendarSettings
import org.persiansms.app.feature.settings.NotificationSettingsScreen
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsTextCache
import org.persiansms.app.feature.sms.SmsInboxScreen
import org.persiansms.app.feature.sms.ThreadCustomizationScreen
import org.persiansms.app.feature.sms.DailyInboxSheet
import org.persiansms.app.feature.sms.SmsRoute
import org.persiansms.app.feature.sms.SmsPermissionSettings
import org.persiansms.app.feature.sms.SmsBackupSettings
import org.persiansms.app.feature.sms.SpamSenderSettings
import org.persiansms.app.feature.sms.SmsSurface
import org.persiansms.app.feature.sms.SmsPagingPresentation
import org.persiansms.app.feature.sms.inboxPagingRequest
import org.persiansms.app.feature.sms.threadPagingRequest
import org.persiansms.app.feature.sms.folderPagingRequest
import org.persiansms.app.feature.sms.collectSmsPages
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.localizedNumber
import org.persiansms.app.feature.sms.conversationBackground
import org.persiansms.app.data.ThreadTheme
import org.persiansms.app.sms.MAX_INBOX_UNREAD_BADGE
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsMessageRow
import androidx.paging.PagingData
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

private enum class AppPage { Loading, Onboarding, Main }

private enum class Destination(
    @StringRes val title: Int,
    @StringRes val description: Int? = null,
    val depth: Int = 0,
    val settingsPage: SettingsPage? = null,
) {
    Inbox(R.string.tab_inbox),
    Spam(R.string.tab_spam, R.string.sms_spam_menu_description, depth = 1),
    Settings(R.string.tab_settings, R.string.sms_settings_menu_description, depth = 1),
    Appearance(SettingsPage.Appearance.title, depth = 2, settingsPage = SettingsPage.Appearance),
    ConversationAppearance(SettingsPage.ConversationAppearance.title, depth = 2, settingsPage = SettingsPage.ConversationAppearance),
    Language(SettingsPage.Language.title, depth = 2, settingsPage = SettingsPage.Language),
    Calendar(SettingsPage.Calendar.title, depth = 2, settingsPage = SettingsPage.Calendar),
    Notifications(SettingsPage.Notifications.title, depth = 2, settingsPage = SettingsPage.Notifications),
    Backup(SettingsPage.Backup.title, depth = 2, settingsPage = SettingsPage.Backup),
    SpamSenders(SettingsPage.SpamSenders.title, depth = 2, settingsPage = SettingsPage.SpamSenders),
    Access(SettingsPage.Access.title, depth = 2, settingsPage = SettingsPage.Access),
    About(SettingsPage.About.title, depth = 2, settingsPage = SettingsPage.About),
    Diagnostics(SettingsPage.Diagnostics.title, depth = 2, settingsPage = SettingsPage.Diagnostics),
    Performance(SettingsPage.Performance.title, depth = 3, settingsPage = SettingsPage.Performance),
}

private enum class HomeItem(
    @StringRes val title: Int,
    @DrawableRes val railIcon: Int,
    @DrawableRes val barIcon: Int,
    val destination: Destination? = null,
) {
    Inbox(R.string.tab_inbox, R.drawable.ic_inbox, R.drawable.ic_chat_tab, Destination.Inbox),
    Spam(R.string.tab_spam, R.drawable.ic_spam, R.drawable.ic_spam, Destination.Spam),
    Contacts(R.string.tab_contacts, R.drawable.ic_people, R.drawable.ic_person),
}

@Composable
internal fun PersianSmsApp(
    state: AppUiState,
    onAction: (AppAction) -> Unit,
    smsState: SmsUiState = SmsUiState(),
    inboxPages: StateFlow<SmsPagingPresentation<SmsConversation>?>? = null,
    dailyInboxMessages: Flow<PagingData<SmsMessageRow>> = flowOf(PagingData.empty()),
    folderPickerPages: StateFlow<SmsPagingPresentation<SmsConversation>?>? = null,
    threadPages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>? = null,
    spamPages: StateFlow<SmsPagingPresentation<SmsConversation>?>? = null,
    spamThreadPages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>? = null,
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

    val colors = MaterialTheme.colorScheme
    val conversation = !state.loading && state.settings.onboardingComplete && smsState.route != SmsRoute.Inbox
    val threadTheme = if (smsState.route is SmsRoute.Thread) {
        smsState.threadPreferences.resolveStyle(state.settings.conversationStyle).theme
    } else ThreadTheme.App
    Surface(
        Modifier.fillMaxSize(),
        color = if (conversation && !smsState.threadCustomizationOpen) {
            conversationBackground(threadTheme, LocalAppDarkTheme.current)
        } else colors.background,
        contentColor = colors.onBackground,
    ) {
        Box(Modifier.fillMaxSize()) {
            val page = when {
                state.loading -> AppPage.Loading
                state.settings.onboardingComplete -> AppPage.Main
                else -> AppPage.Onboarding
            }
            AnimatedPage(page, Modifier.fillMaxSize(), clipBounds = false, direction = { from, _ ->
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
                            state = smsState,
                            scan = spamScan.collectAsStateWithLifecycle(initialValue = null).value,
                            onSmsAction = onSmsAction,
                            onRequestAccess = { onSmsAction(SmsAction.RequestInitialAccess) },
                            onFinish = { onAction(AppAction.CompleteOnboarding) },
                        )
                        AppPage.Main -> AppShell(
                            state = state,
                            onAction = onAction,
                            smsState = smsState,
                            inboxPages = inboxPages,
                            dailyInboxMessages = dailyInboxMessages,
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
            ) { data ->
                Snackbar(
                    snackbarData = data,
                    shape = MaterialTheme.shapes.large,
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurface,
                    dismissActionContentColor = colors.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun AppShell(
    state: AppUiState,
    onAction: (AppAction) -> Unit,
    smsState: SmsUiState,
    inboxPages: StateFlow<SmsPagingPresentation<SmsConversation>?>?,
    dailyInboxMessages: Flow<PagingData<SmsMessageRow>>,
    folderPickerPages: StateFlow<SmsPagingPresentation<SmsConversation>?>?,
    threadPages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>?,
    spamPages: StateFlow<SmsPagingPresentation<SmsConversation>?>?,
    spamThreadPages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>?,
    spamScan: Flow<SmsScan?>,
    adaptiveSpam: Flow<AdaptiveSpamState?>,
    onSmsAction: (SmsAction) -> Unit,
    contacts: SmsContacts?,
) {
    val settings = state.settings
    var selected by rememberSaveable { mutableStateOf(Destination.Inbox) }
    var opened by rememberSaveable { mutableStateOf(0L) }
    val scrollStates = rememberSaveableStateHolder()
    val smsTextCache = remember(smsState.readAccessGeneration) { SmsTextCache() }
    val openingInbox = smsState.openInbox != 0L && opened != smsState.openInbox
    val visibleDestination = if (openingInbox) Destination.Inbox else selected
    var lastSmsDestination by rememberSaveable { mutableStateOf(Destination.Inbox) }
    val smsDestination = when (visibleDestination) {
        Destination.Inbox, Destination.Spam -> visibleDestination
        else -> lastSmsDestination
    }
    SideEffect { if (lastSmsDestination != smsDestination) lastSmsDestination = smsDestination }
    val archive = smsDestination == Destination.Spam
    val inboxItems = (if (archive) spamPages else inboxPages).collectSmsPages(smsState.inboxPagingRequest(archive), smsState.readAccessGeneration)
    val threadRequest = smsState.threadPagingRequest(archive)
    val threadItems = (if (archive) spamThreadPages else threadPages).collectSmsPages(
        threadRequest, smsState.readAccessGeneration, retainInactive = true,
    )
    val folderItems = folderPickerPages.collectSmsPages(smsState.folderPagingRequest(), smsState.readAccessGeneration)
    fun goBack() {
        selected = when {
            selected == Destination.Performance -> Destination.Diagnostics
            selected.settingsPage != null -> Destination.Settings
            else -> Destination.Inbox
        }
    }
    val openSettings = { selected = Destination.Settings }
    val openContacts = { onSmsAction(SmsAction.OpenContactPicker(forNewMessage = true)) }
    val selectHomeItem: (HomeItem) -> Unit = { item ->
        val destination = item.destination
        if (destination == null) openContacts() else selected = destination
    }
    BackHandler(enabled = visibleDestination != Destination.Inbox, onBack = ::goBack)
    if (BuildConfig.DEBUG) {
        val screen = when (visibleDestination) {
            Destination.Inbox, Destination.Spam -> {
                val spam = visibleDestination == Destination.Spam
                val prefix = when (smsState.route) {
                    is SmsRoute.Thread -> if (spam) "archive_thread" else "thread"
                    SmsRoute.Inbox -> if (spam) "archive" else "inbox"
                    else -> "composer"
                }
                val query = when (smsState.route) {
                    is SmsRoute.Thread -> smsState.threadQuery
                    SmsRoute.Inbox -> if (spam) smsState.spamQuery else smsState.query
                    else -> ""
                }
                if (query.isBlank()) prefix else prefix + "_search"
            }
            else -> visibleDestination.name
        }
        PerfScreen(screen)
    }
    LaunchedEffect(smsState.openInbox) {
        if (openingInbox) {
            opened = smsState.openInbox
            selected = Destination.Inbox
        }
    }
    LaunchedEffect(smsState.unsubscribe.open) {
        if (smsState.unsubscribe.open && selected != Destination.Spam) {
            selected = Destination.Spam
        }
    }
    LaunchedEffect(visibleDestination) {
        Diagnostics.record(
            DiagnosticKind.NAVIGATION, DiagnosticComponent.APP,
            stage = when (visibleDestination) {
                Destination.Inbox -> DiagnosticStage.INBOX
                Destination.Spam -> DiagnosticStage.SPAM
                else -> DiagnosticStage.SETTINGS
            },
        )
        onSmsAction(
            SmsAction.SurfaceShown(
                when (visibleDestination) {
                    Destination.Inbox -> SmsSurface.Inbox
                    Destination.Spam -> SmsSurface.Spam
                    else -> SmsSurface.Other
                },
            ),
        )
    }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
    ) {
        val density = LocalDensity.current
        val safeDrawing = WindowInsets.safeDrawing
        val ime = WindowInsets.ime
        val bottomInsets = remember(safeDrawing, ime) { safeDrawing.only(WindowInsetsSides.Bottom).exclude(ime) }
        val bottomPadding = bottomInsets.asPaddingValues()
        val height = maxHeight
        val wide = maxWidth >= 600.dp && remember(height, density, safeDrawing, ime) {
            derivedStateOf {
                with(density) { height - maxOf(safeDrawing.getBottom(this), ime.getBottom(this)).toDp() >= 320.dp }
            }
        }.value
        val primary = visibleDestination == Destination.Inbox && smsState.route == SmsRoute.Inbox
        val showHomeNavigation = primary || visibleDestination == Destination.Spam && smsState.route == SmsRoute.Inbox
        val showBottomNavigation = !wide && showHomeNavigation
        val navigationHeight = remember(density) { mutableStateOf(84.dp) }
        val navigationOverlay = remember(navigationHeight, bottomPadding) {
            { navigationHeight.value + bottomPadding.calculateBottomPadding() + Space.small }
        }
        val bottomOverlay = navigationOverlay.takeUnless { wide }
        Box(Modifier.fillMaxSize().imePadding()) {
            Row(Modifier.fillMaxSize().then(if (showBottomNavigation) Modifier else Modifier.padding(bottomPadding))) {
                if (wide && showHomeNavigation) {
                    SideNavigation(visibleDestination, selectHomeItem)
                }

                Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                    SmsInboxScreen(
                        state = smsState,
                        contacts = contacts,
                        textCache = smsTextCache,
                        conversations = inboxItems,
                        folderPickerItems = folderItems,
                        messages = threadItems,
                        threadRequest = threadRequest,
                        spamScan = spamScan,
                        adaptiveSpam = adaptiveSpam,
                        onOpenSettings = openSettings,
                        defaultTextScale = settings.messageTextScale,
                        globalStyle = settings.conversationStyle,
                        onAction = onSmsAction,
                        spam = archive,
                        bottomOverlay = bottomOverlay,
                        active = visibleDestination == smsDestination,
                    ) { smsContent ->
                        AnimatedPage(
                            page = visibleDestination,
                            modifier = Modifier.widthIn(max = Space.contentWidth).fillMaxSize(),
                            direction = { from, to -> to.depth.compareTo(from.depth) },
                        ) { destination ->
                            val inboxList = destination == Destination.Inbox && smsState.route == SmsRoute.Inbox
                            val pagePadding = Modifier.fillMaxSize().padding(horizontal = if (wide) Space.medium else 10.dp)
                                .padding(
                                    top = if (inboxList) 0.dp else Space.small,
                                    bottom = if (showBottomNavigation) 0.dp else Space.small,
                                )
                            if (destination == Destination.ConversationAppearance) {
                                Box(pagePadding) {
                                    ThreadCustomizationScreen(
                                        title = destination.title,
                                        savedStyle = settings.conversationStyle,
                                        globalStyle = null,
                                        defaultScale = settings.messageTextScale,
                                        saving = state.conversationStyleSaving,
                                        saveFailed = state.conversationStyleSaveFailed,
                                        onSave = { if (it != null) onAction(AppAction.SaveConversationStyle(it)) },
                                        onClose = {
                                            onAction(AppAction.CloseConversationStyle(it))
                                            goBack()
                                        },
                                        active = destination == visibleDestination,
                                    )
                                }
                            } else scrollStates.SaveableStateProvider(destination.name) {
                                val scrollable = destination == Destination.Settings || destination.settingsPage != null
                                Column(pagePadding) {
                                    val spamThread = (smsState.route as? SmsRoute.Thread)?.spam == true
                                    if (scrollable || destination == Destination.Spam && !spamThread) {
                                        PageToolbar(destination.title, onBack = ::goBack)
                                    }
                                    when (destination) {
                                        Destination.Inbox, Destination.Spam -> smsContent()
                                        Destination.Settings -> SettingsScreen(
                                            settings, state.language, smsState.access, smsState.notificationsEnabled, smsState.spamSenders.size,
                                            Modifier.weight(1f),
                                        ) { page ->
                                            selected = Destination.entries.first { it.settingsPage == page }
                                        }
                                        else -> Column(
                                            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                                                .padding(horizontal = Space.small, vertical = Space.medium),
                                        ) {
                                            when (destination.settingsPage) {
                                                null -> Unit
                                                SettingsPage.Appearance -> AppearanceSettings(settings.theme, onAction)
                                                SettingsPage.ConversationAppearance -> Unit
                                                SettingsPage.Language -> LanguageSettings(state.language, onAction)
                                                SettingsPage.Calendar -> CalendarSettings(settings.calendar, onAction)
                                                SettingsPage.Notifications -> NotificationSettingsScreen(
                                                    settings.notifications, smsState, onAction, onSmsAction,
                                                )
                                                SettingsPage.Backup -> SmsBackupSettings(smsState, onSmsAction)
                                                SettingsPage.SpamSenders -> SpamSenderSettings(smsState, onSmsAction)
                                                SettingsPage.Access -> SmsPermissionSettings(smsState, onSmsAction)
                                                SettingsPage.About -> AboutSettings()
                                                SettingsPage.Diagnostics -> DiagnosticsSettings { selected = Destination.Performance }
                                                SettingsPage.Performance -> PerformanceSettings()
                                            }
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
                val gradient = remember(background) {
                    Brush.verticalGradient(
                        0f to background.copy(alpha = 0f),
                        0.24f to background.copy(alpha = 0.10f),
                        0.52f to background.copy(alpha = 0.45f),
                        0.8f to background.copy(alpha = 0.86f),
                        1f to background,
                    )
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(gradient).padding(bottomPadding).height(56.dp),
                )
                BottomNavigation(
                    smsState.inboxUnread,
                    visibleDestination,
                    Modifier.align(Alignment.BottomCenter).padding(bottomPadding).onSizeChanged {
                        navigationHeight.value = with(density) { it.height.toDp() }
                    },
                    onSelect = selectHomeItem,
                )
            }
            if (primary) {
                smsState.dailyInboxSection?.let { section ->
                    DailyInboxSheet(section, smsState, dailyInboxMessages, contacts) { onSmsAction(SmsAction.DismissDailyInbox) }
                }
            }
            smsState.classificationReport?.let { report -> ClassificationReportSheet(report, onSmsAction) }
        }
    }
}

@Composable
private fun BottomNavigation(unread: Int, destination: Destination, modifier: Modifier, onSelect: (HomeItem) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val dark = LocalAppDarkTheme.current
    val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val glass = Modifier.glassSurface(CircleShape, floatingBarTint())
    Surface(
        modifier = modifier.widthIn(max = 320.dp * fontScale).fillMaxWidth()
            .padding(start = Space.medium, top = Space.small, end = Space.medium, bottom = 20.dp)
            .lightFloatingShadow()
            .then(glass),
        color = Color.Transparent,
        shape = CircleShape,
    ) {
        Row(
            Modifier.padding(Space.tiny).height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            HomeItem.entries.forEach { item ->
                val active = item.destination == destination
                val interaction = if (item.destination != null) {
                    Modifier.selectable(selected = active, role = Role.Tab) { onSelect(item) }
                } else Modifier.clickable(role = Role.Button) { onSelect(item) }
                Surface(
                    modifier = Modifier.weight(1f).fillMaxHeight().clip(CircleShape).then(interaction),
                    shape = CircleShape,
                    color = if (active) colors.primaryContainer.copy(alpha = if (dark) 0.68f else 0.90f) else Color.Transparent,
                    contentColor = if (active) colors.onPrimaryContainer else colors.secondary,
                ) {
                    Column(
                        Modifier.heightIn(min = Space.touch).padding(horizontal = Space.tiny, vertical = Space.tiny),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (item == HomeItem.Inbox) {
                            BadgedBox(badge = {
                                if (unread > 0) InboxUnreadBadge(unread)
                            }) { AppIcon(item.barIcon) }
                        } else {
                            AppIcon(item.barIcon)
                        }
                        Text(
                            stringResource(item.title),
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
private fun InboxUnreadBadge(count: Int) {
    val limit = MAX_INBOX_UNREAD_BADGE
    val number = localizedNumber(minOf(count, limit))
    val overflow = count > limit
    val label = if (overflow) stringResource(R.string.sms_unread_badge_more, number)
    else pluralStringResource(R.plurals.sms_unread, count, number)
    Badge(
        containerColor = unreadBadgeColor(),
        contentColor = Color.White,
    ) {
        Text(
            if (overflow) stringResource(R.string.sms_unread_badge_overflow, number) else number,
            modifier = Modifier.clearAndSetSemantics { contentDescription = label },
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun SideNavigation(destination: Destination, onSelect: (HomeItem) -> Unit) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surface,
        windowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            HomeItem.entries.forEach { item ->
                NavigationRailItem(
                    selected = item.destination == destination,
                    onClick = { onSelect(item) },
                    icon = { AppIcon(item.railIcon) },
                    label = {
                        Text(
                            stringResource(item.title),
                            style = MaterialTheme.typography.labelMedium,
                            textAlign = TextAlign.Center,
                        )
                    },
                )
            }
        }
    }
}

