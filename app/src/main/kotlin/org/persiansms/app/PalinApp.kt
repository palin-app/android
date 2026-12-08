package org.persiansms.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import org.persiansms.app.data.ThreadTheme
import org.persiansms.app.data.sms.AdaptiveSpamState
import org.persiansms.app.sms.HistoryScanProgress
import org.persiansms.app.design.AnimatedPage
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.Space
import org.persiansms.app.design.showLoadingFeedback
import org.persiansms.app.feature.onboarding.OnboardingScreen
import org.persiansms.app.feature.sms.DailyInboxRequest
import org.persiansms.app.feature.sms.HomeSmsPageLoader
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsPagingPresentation
import org.persiansms.app.feature.sms.SmsRoute
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.sms.collectHomeSmsPages
import org.persiansms.app.feature.sms.conversationBackground
import org.persiansms.app.feature.sms.homeSmsTab
import org.persiansms.app.feature.sms.isLoadingFirstPage
import org.persiansms.app.sms.SmsContacts
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsMessageRow

private enum class AppPage { Loading, Onboarding, Main }

@Composable
internal fun PalinApp(
    state: AppUiState,
    onAction: (AppAction) -> Unit,
    smsState: SmsUiState = SmsUiState(),
    loadHomePages: HomeSmsPageLoader? = null,
    dailyInboxRequest: StateFlow<DailyInboxRequest?>? = null,
    dailyInboxMessages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>? = null,
    folderPickerPages: StateFlow<SmsPagingPresentation<SmsConversation>?>? = null,
    threadPages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>? = null,
    spamThreadPages: StateFlow<SmsPagingPresentation<SmsMessageRow>?>? = null,
    spamScan: Flow<HistoryScanProgress?> = emptyFlow(),
    adaptiveSpam: Flow<AdaptiveSpamState?> = emptyFlow(),
    onSmsAction: (SmsAction) -> Unit = {},
    contacts: SmsContacts? = null,
    appLockSettings: @Composable () -> Unit = {},
) {
    val snackbars = remember { SnackbarHostState() }
    val notice = (state.notice ?: smsState.notice)?.let { stringResource(it) }

    LaunchedEffect(notice) {
        if (notice != null) {
            snackbars.showSnackbar(notice, withDismissAction = true)
            if (state.notice != null) onAction(AppAction.DismissNotice) else onSmsAction(SmsAction.DismissNotice)
        }
    }

    val selection = rememberSaveable { mutableStateOf(Destination.Inbox) }
    var opened by rememberSaveable { mutableStateOf(0L) }
    val homeReady = !state.loading && state.settings.onboardingComplete
    val openingHome = smsState.openHome != 0L && opened != smsState.openHome
    val requestedHome = if (smsState.openHomeSpam) Destination.Spam else Destination.Inbox
    val visibleDestination = if (openingHome) requestedHome else selection.value
    val homeList = smsState.route == SmsRoute.Inbox && visibleDestination != Destination.Settings
    val spamVisible = visibleDestination == Destination.Spam
    val pages = collectHomeSmsPages(
        smsState,
        smsState.homeSmsTab(spamVisible).takeIf { homeList },
        loadHomePages.takeIf { state.loading || homeReady },
    )
    val firstPage = if (spamVisible) pages.spam else pages.inbox
    var startupComplete by remember { mutableStateOf(false) }
    LaunchedEffect(homeReady, startupComplete) {
        if (homeReady && !startupComplete) {
            delay(750)
            startupComplete = true
        }
    }
    val waitingForFirstPage = !startupComplete && homeReady && homeList && firstPage != null && (
        !smsState.access.roleReady || smsState.access.read &&
            (!smsState.inboxPagingReady(spamVisible) || firstPage.isLoadingFirstPage() || pages.warming?.value == true)
        )
    if (homeReady && !waitingForFirstPage && !startupComplete) {
        SideEffect { startupComplete = true }
    }
    LaunchedEffect(homeReady, smsState.openHome) {
        if (homeReady && openingHome) {
            opened = smsState.openHome
            selection.value = requestedHome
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
                state.loading || waitingForFirstPage -> AppPage.Loading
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
                            selection = selection,
                            visibleDestination = visibleDestination,
                            inboxItems = pages.inbox,
                            dailyInboxRequest = dailyInboxRequest,
                            dailyInboxMessages = dailyInboxMessages,
                            folderPickerPages = folderPickerPages,
                            threadPages = threadPages,
                            spamItems = pages.spam,
                            spamThreadPages = spamThreadPages,
                            spamScan = spamScan,
                            adaptiveSpam = adaptiveSpam,
                            onSmsAction = onSmsAction,
                            contacts = contacts,
                            appLockSettings = appLockSettings,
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
