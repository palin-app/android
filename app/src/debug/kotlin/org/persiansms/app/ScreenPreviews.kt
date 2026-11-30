package org.persiansms.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.paging.PagingData
import kotlinx.coroutines.flow.flowOf
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.AppSettings
import org.persiansms.app.data.ThemeMode
import org.persiansms.app.design.PersianTheme
import org.persiansms.app.design.Space
import org.persiansms.app.feature.sms.SmsArchiveScreen
import org.persiansms.app.feature.sms.SmsUiState
import org.persiansms.app.feature.protection.ProtectionScreen
import org.persiansms.app.feature.protection.ProtectionUiState
import org.persiansms.app.feature.settings.SettingsScreen

@Preview(widthDp = 393, heightDp = 800)
@Preview(widthDp = 320, heightDp = 620, fontScale = 1.5f)
@Composable
private fun OnboardingPreview() {
    val settings = AppSettings(theme = ThemeMode.Light)
    PersianTheme(settings) {
        PersianSmsApp(AppUiState(settings, loading = false), onAction = {})
    }
}

@Preview(widthDp = 393, heightDp = 800)
@Preview(widthDp = 660, heightDp = 370, fontScale = 1.3f)
@Composable
private fun InboxPreview() {
    val settings = AppSettings(onboardingComplete = true, theme = ThemeMode.Light)
    PersianTheme(settings) {
        PersianSmsApp(AppUiState(settings, loading = false), onAction = {})
    }
}

@Preview(widthDp = 393, heightDp = 800)
@Composable
private fun ArchiveDarkPreview() {
    PreviewPage(ThemeMode.Dark, scroll = false) {
        SmsArchiveScreen(SmsUiState(), pages = flowOf(PagingData.empty()), onAction = {})
    }
}

@Preview(widthDp = 393, heightDp = 800)
@Composable
private fun ProtectionPreview() {
    PreviewPage(ThemeMode.Light, scroll = false) {
        ProtectionScreen(
            filteringActive = true,
            canRead = true,
            state = ProtectionUiState(),
            review = flowOf(PagingData.empty()),
            onAction = {},
        )
    }
}

@Preview(widthDp = 393, heightDp = 800)
@Composable
private fun SettingsAmoledPreview() {
    PreviewPage(ThemeMode.Amoled) { settings ->
        SettingsScreen(settings, AppLanguage.Persian, onAction = {})
    }
}

@Composable
private fun PreviewPage(theme: ThemeMode, scroll: Boolean = true, content: @Composable (AppSettings) -> Unit) {
    val settings = AppSettings(onboardingComplete = true, theme = theme)
    PersianTheme(settings) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            val scrolling = if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier
            Box(scrolling.padding(Space.gutter)) {
                content(settings)
            }
        }
    }
}
