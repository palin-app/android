package org.persiansms.app

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import org.persiansms.app.data.AppSettings
import org.persiansms.app.data.ThemeMode
import org.persiansms.app.design.PersianTheme
import org.persiansms.app.design.Space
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
private fun SettingsAmoledPreview() {
    val settings = AppSettings(onboardingComplete = true, theme = ThemeMode.Amoled)
    PersianTheme(settings) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Surface(
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(Space.gutter),
                color = MaterialTheme.colorScheme.background,
            ) {
                SettingsScreen(settings, onAction = {})
            }
        }
    }
}
