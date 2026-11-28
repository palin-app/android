package org.persiansms.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first

internal enum class ThemeMode(val key: String) {
    System("system"),
    Light("light"),
    Dark("dark"),
    Amoled("amoled"),
}

internal data class AppSettings(
    val onboardingComplete: Boolean = false,
    val theme: ThemeMode = ThemeMode.System,
    val dynamicColor: Boolean = false,
    val languageInitialized: Boolean = false,
)

private val Context.settingsStore by preferencesDataStore(name = "settings")
private val onboardingKey = booleanPreferencesKey("onboarding_complete")
private val themeKey = stringPreferencesKey("theme_mode")
private val dynamicColorKey = booleanPreferencesKey("dynamic_color")
private val languageInitializedKey = booleanPreferencesKey("language_initialized")

internal class SettingsRepository(context: Context) {
    private val store = context.applicationContext.settingsStore

    suspend fun load(): AppSettings = store.data.first().toSettings()

    suspend fun completeOnboarding(): AppSettings =
        store.edit { it[onboardingKey] = true }.toSettings()

    suspend fun setTheme(theme: ThemeMode): AppSettings =
        store.edit { it[themeKey] = theme.key }.toSettings()

    suspend fun setDynamicColor(enabled: Boolean): AppSettings =
        store.edit { it[dynamicColorKey] = enabled }.toSettings()

    suspend fun markLanguageInitialized(): AppSettings =
        store.edit { it[languageInitializedKey] = true }.toSettings()

    private fun Preferences.toSettings(): AppSettings = AppSettings(
        onboardingComplete = this[onboardingKey] ?: false,
        theme = ThemeMode.entries.find { it.key == this[themeKey] } ?: ThemeMode.System,
        dynamicColor = this[dynamicColorKey] ?: false,
        languageInitialized = this[languageInitializedKey] ?: false,
    )
}
