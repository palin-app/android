package org.persiansms.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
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
    val theme: ThemeMode = ThemeMode.Dark,
    val dynamicColor: Boolean = false,
    val languageInitialized: Boolean = false,
    val messageTextScale: Float = 1f,
    val notifications: NotificationSettings = NotificationSettings(),
    val notificationPermissionRequested: Boolean = false,
)

internal data class NotificationSettings(
    val sound: Boolean = true,
    val vibration: Boolean = true,
    val previews: Boolean = true,
    val lockScreenPreviews: Boolean = false,
)

internal enum class NotificationOption(val key: Preferences.Key<Boolean>) {
    Sound(booleanPreferencesKey("notification_sound")),
    Vibration(booleanPreferencesKey("notification_vibration")),
    Previews(booleanPreferencesKey("notification_previews")),
    LockScreenPreviews(booleanPreferencesKey("notification_lock_screen_previews")),
}

internal val messageTextScaleRange = 0.875f..2f

private val Context.settingsStore by preferencesDataStore(name = "settings")
private val onboardingKey = booleanPreferencesKey("onboarding_complete")
private val themeKey = stringPreferencesKey("theme_mode")
private val dynamicColorKey = booleanPreferencesKey("dynamic_color")
private val languageInitializedKey = booleanPreferencesKey("language_initialized")
private val messageTextScaleKey = floatPreferencesKey("message_text_scale")
private val mutedThreadsKey = stringSetPreferencesKey("notification_muted_threads")
private val notificationPermissionRequestedKey = booleanPreferencesKey("notification_permission_requested")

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

    suspend fun setMessageTextScale(scale: Float): AppSettings =
        store.edit { it[messageTextScaleKey] = scale.coerceIn(messageTextScaleRange) }.toSettings()

    suspend fun setNotificationOption(option: NotificationOption, enabled: Boolean): AppSettings =
        store.edit { it[option.key] = enabled }.toSettings()

    suspend fun markNotificationPermissionRequested(): AppSettings =
        store.edit { it[notificationPermissionRequestedKey] = true }.toSettings()

    suspend fun isThreadMuted(threadId: Long): Boolean =
        threadId.toString() in store.data.first()[mutedThreadsKey].orEmpty()

    suspend fun setThreadMuted(threadId: Long, muted: Boolean) {
        val id = threadId.toString()
        store.edit {
            val threads = it[mutedThreadsKey].orEmpty()
            it[mutedThreadsKey] = if (muted) threads + id else threads - id
        }
    }

    private fun Preferences.toSettings(): AppSettings = AppSettings(
        onboardingComplete = this[onboardingKey] ?: false,
        theme = ThemeMode.entries.find { it.key == this[themeKey] } ?: ThemeMode.Dark,
        dynamicColor = this[dynamicColorKey] ?: false,
        languageInitialized = this[languageInitializedKey] ?: false,
        messageTextScale = this[messageTextScaleKey]?.takeIf(Float::isFinite)?.coerceIn(messageTextScaleRange) ?: 1f,
        notifications = NotificationSettings(
            sound = this[NotificationOption.Sound.key] ?: true,
            vibration = this[NotificationOption.Vibration.key] ?: true,
            previews = this[NotificationOption.Previews.key] ?: true,
            lockScreenPreviews = this[NotificationOption.LockScreenPreviews.key] ?: false,
        ),
        notificationPermissionRequested = this[notificationPermissionRequestedKey] ?: false,
    )
}
