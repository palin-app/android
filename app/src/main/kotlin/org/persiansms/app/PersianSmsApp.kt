package org.persiansms.app

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.persiansms.app.data.AppSettings
import org.persiansms.app.design.AppIcon
import org.persiansms.app.design.BrandLockup
import org.persiansms.app.design.Motion
import org.persiansms.app.design.Space
import org.persiansms.app.feature.archive.ArchiveScreen
import org.persiansms.app.feature.inbox.InboxScreen
import org.persiansms.app.feature.onboarding.OnboardingScreen
import org.persiansms.app.feature.protection.ProtectionScreen
import org.persiansms.app.feature.settings.SettingsScreen

private enum class Destination(@StringRes val title: Int, @DrawableRes val icon: Int) {
    Inbox(R.string.tab_inbox, R.drawable.ic_inbox),
    Archive(R.string.tab_archive, R.drawable.ic_archive),
    Protection(R.string.tab_protection, R.drawable.ic_shield),
    Settings(R.string.tab_settings, R.drawable.ic_settings),
}

@Composable
internal fun PersianSmsApp(state: AppUiState, onAction: (AppAction) -> Unit) {
    val snackbars = remember { SnackbarHostState() }
    val notice = state.notice?.let { stringResource(it) }

    LaunchedEffect(notice) {
        if (notice != null) {
            snackbars.showSnackbar(notice, withDismissAction = true)
            onAction(AppAction.DismissNotice)
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            when {
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                !state.settings.onboardingComplete -> OnboardingScreen {
                    onAction(AppAction.CompleteOnboarding)
                }
                else -> AppShell(state.settings, onAction)
            }
            SnackbarHost(
                hostState = snackbars,
                modifier = Modifier.align(Alignment.TopCenter).widthIn(max = Space.contentWidth),
            )
        }
    }
}

@Composable
private fun AppShell(settings: AppSettings, onAction: (AppAction) -> Unit) {
    var selected by rememberSaveable { mutableStateOf(Destination.Inbox) }
    val scrollStates = rememberSaveableStateHolder()
    BackHandler(enabled = selected != Destination.Inbox) { selected = Destination.Inbox }

    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            BrandLockup(
                Modifier.widthIn(max = Space.contentWidth)
                    .fillMaxWidth()
                    .padding(horizontal = Space.gutter, vertical = Space.compact),
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Crossfade(
            targetState = selected,
            modifier = Modifier.weight(1f).widthIn(max = Space.contentWidth).fillMaxWidth(),
            animationSpec = tween(Motion.ScreenFadeMillis),
            label = "destination",
        ) { destination ->
            scrollStates.SaveableStateProvider(destination.name) {
                Box(
                    Modifier.fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Space.gutter, vertical = Space.gutter),
                ) {
                    when (destination) {
                        Destination.Inbox -> InboxScreen()
                        Destination.Archive -> ArchiveScreen()
                        Destination.Protection -> ProtectionScreen()
                        Destination.Settings -> SettingsScreen(settings, onAction)
                    }
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                            onClick = { selected = destination },
                            icon = { AppIcon(destination.icon) },
                            label = {
                                Text(
                                    stringResource(destination.title),
                                    style = MaterialTheme.typography.labelMedium,
                                    textAlign = TextAlign.Center,
                                )
                            },
                        )
                    }
                }
            }
        }
    }
}
