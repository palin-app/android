package org.persiansms.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.paging.compose.LazyPagingItems
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.sms.HistoryScanProgress
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.PageToolbar
import org.persiansms.app.design.Space
import org.persiansms.app.diagnostics.DiagnosticComponent
import org.persiansms.app.diagnostics.DiagnosticKind
import org.persiansms.app.diagnostics.DiagnosticStage
import org.persiansms.app.diagnostics.Diagnostics
import org.persiansms.app.feature.settings.AboutSettings
import org.persiansms.app.feature.settings.AppearanceSettings
import org.persiansms.app.feature.settings.CalendarSettings
import org.persiansms.app.feature.settings.DiagnosticsSettings
import org.persiansms.app.feature.settings.LanguageSettings
import org.persiansms.app.feature.settings.NotificationSettingsScreen
import org.persiansms.app.feature.settings.SettingsPage
import org.persiansms.app.feature.settings.SettingsScreen
import org.persiansms.app.feature.sms.ClassificationReportSheet
import org.persiansms.app.feature.sms.DailyInboxRequest
import org.persiansms.app.feature.sms.DailyInboxSection
import org.persiansms.app.feature.sms.DailyInboxSheet
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsBackupSettings
import org.persiansms.app.feature.sms.PalayTrainingDialog
import org.persiansms.app.feature.sms.SmsPagingPresentation
import org.persiansms.app.feature.sms.SmsPermissionSettings
import org.persiansms.app.feature.sms.SmsRoute
import org.persiansms.app.feature.sms.SmsSurface
import org.persiansms.app.feature.sms.SmsTextCache
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.SpamSenderSettings
import org.persiansms.app.feature.sms.ThreadCustomizationScreen
import org.persiansms.app.feature.sms.collectSmsPages
import org.persiansms.app.feature.sms.folderPagingRequest
import org.persiansms.app.feature.sms.inbox.rememberSmsInboxPresentation
import org.persiansms.app.feature.sms.threadPagingRequest
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsMessageRow

@Composable
internal fun AppShell(
    state: AppUiState,
    onAction: (AppAction) -> Unit,
    smsState: SmsUiState,
    selection: MutableState<Destination>,
    visibleDestination: Destination,
    inboxItems: LazyPagingItems<SmsConversation>?,
    dailyInboxRequest: StateFlow<DailyInboxRequest?>?,
    dailyInboxMessages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>?,
    folderPickerPages: StateFlow<SmsPagingPresentation<SmsConversation>?>?,
    threadPages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>?,
    spamItems: LazyPagingItems<SmsConversation>?,
    spamThreadPages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>?,
    spamScan: Flow<HistoryScanProgress?>,
    adaptiveSpam: Flow<AdaptiveSpamState?>,
    onSmsAction: (SmsAction) -> Unit,
    contacts: SmsContacts?,
) {
    val settings = state.settings
    var selected by selection
    val scrollStates = rememberSaveableStateHolder()
    val smsTextCache = remember(smsState.readAccessGeneration) { SmsTextCache() }
    val inboxActive = visibleDestination == Destination.Inbox
    val spamActive = visibleDestination == Destination.Spam
    val inboxThreadRequest = smsState.threadPagingRequest(false)
    val spamThreadRequest = smsState.threadPagingRequest(true)
    val inboxThreadItems = if (inboxItems != null) {
        threadPages.collectSmsPages(inboxThreadRequest, smsState.readAccessGeneration, retainInactive = true)
    } else null
    val spamThreadItems = if (spamItems != null) {
        spamThreadPages.collectSmsPages(spamThreadRequest, smsState.readAccessGeneration, retainInactive = true)
    } else null
    val folderItems = folderPickerPages.collectSmsPages(smsState.folderPagingRequest(), smsState.readAccessGeneration)
    fun goBack() {
        selected = when {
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
                    val inbox = if (inboxItems != null && inboxThreadItems != null) rememberSmsInboxPresentation(
                        state = smsState,
                        contacts = contacts,
                        textCache = smsTextCache,
                        conversations = inboxItems,
                        folderPickerItems = folderItems,
                        messages = inboxThreadItems,
                        threadRequest = inboxThreadRequest,
                        spamScan = spamScan,
                        adaptiveSpam = adaptiveSpam,
                        onOpenSettings = openSettings,
                        defaultTextScale = settings.messageTextScale,
                        globalStyle = settings.conversationStyle,
                        onAction = onSmsAction,
                        bottomOverlay = bottomOverlay,
                        active = inboxActive,
                    ) else null
                    val spam = if (spamItems != null && spamThreadItems != null) rememberSmsInboxPresentation(
                        state = smsState,
                        contacts = contacts,
                        textCache = smsTextCache,
                        conversations = spamItems,
                        messages = spamThreadItems,
                        threadRequest = spamThreadRequest,
                        spamScan = spamScan,
                        adaptiveSpam = adaptiveSpam,
                        onOpenSettings = openSettings,
                        defaultTextScale = settings.messageTextScale,
                        globalStyle = settings.conversationStyle,
                        onAction = onSmsAction,
                        spam = true,
                        bottomOverlay = bottomOverlay,
                        active = spamActive,
                    ) else null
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
                                    Destination.Inbox -> inbox?.content?.invoke()
                                    Destination.Spam -> spam?.content?.invoke()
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
                                            SettingsPage.Diagnostics -> DiagnosticsSettings()
                                        }
                                    }
                                }
                            }
                        }
                    }
                    inbox?.park?.invoke()
                    spam?.park?.invoke()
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
                    DailyInboxSheet(
                        section, smsState, dailyInboxRequest, dailyInboxMessages, contacts,
                        onDismiss = { onSmsAction(SmsAction.DismissDailyInbox) },
                        onOpenConversation = { row, request ->
                            onSmsAction(SmsAction.OpenThread(row, spam = section == DailyInboxSection.Spam, dailyRequest = request))
                        },
                    )
                }
            }
            smsState.classificationReport?.let { report -> ClassificationReportSheet(report, onSmsAction) }
            smsState.palayExport?.let { PalayTrainingDialog(it, onSmsAction) }
        }
    }
}
